import { api, toast } from './shared.js';

/* --- STATE: saved events (Tasnia, Sprint 2, F9) ---
 * Which events the user saved and in which collections. Every ♡ button with data-bookmark="<id>"
 * shows the same state. Changes fire 'ayojon:bookmarkschange' so pages showing saves can refresh.
 */
export function createBookmarks({request = api, getUser, notify = toast, root = document}) {
  let saved = new Map();      // eventId -> Set of collection ids
  let collections = [];       // the user's collections, wishlist first
  let wishlistId = null;
  let epoch = 0;              // changes only when the account is reset
  let accountId = getUser()?.id ?? null;
  let refreshId = 0;
  let mutationVersion = 0;
  let writes = 0;
  const pending = new Set();  // events whose ♡ request is still running

  const wishlistHas = id => wishlistId !== null && Boolean(saved.get(Number(id))?.has(wishlistId));

  function changed() {
    paint();
    root.dispatchEvent(new CustomEvent('ayojon:bookmarkschange'));
  }

  function reset() {
    epoch++;
    refreshId++;
    mutationVersion++;
    writes = 0;
    accountId = getUser()?.id ?? null;
    saved = new Map();
    collections = [];
    wishlistId = null;
    pending.clear();
    changed();
  }

  function syncAccount() {
    if ((getUser()?.id ?? null) !== accountId) reset();
  }

  async function refresh() {
    syncAccount();
    if (!getUser()) { reset(); return; }
    // Never replace optimistic writes with a snapshot taken before they commit.
    if (writes) return;
    const token = epoch, requestId = ++refreshId, revision = mutationVersion;
    try {
      const [list, refs] = await Promise.all([request('/api/collections'), request('/api/collections/saved-events')]);
      if (token !== epoch || requestId !== refreshId || revision !== mutationVersion || writes) return;
      collections = list;
      wishlistId = list.find(collection => collection.wishlist)?.id ?? null;
      saved = new Map(refs.map(ref => [ref.eventId, new Set(ref.collectionIds)]));
      changed();
    } catch {
      // The ♡ buttons stay usable; the next save or page visit tries again.
    }
  }

  function setLocal(eventId, collectionId, on) {
    const id = Number(eventId);
    const set = saved.get(id) || new Set();
    if (on) set.add(collectionId); else set.delete(collectionId);
    if (set.size) saved.set(id, set); else saved.delete(id);
    const collection = collections.find(item => item.id === collectionId);
    if (collection) collection.eventCount = Math.max(0, collection.eventCount + (on ? 1 : -1));
  }

  /** ♡ on a card or the detail page: add to or remove from the wishlist. */
  async function toggle(eventId) {
    syncAccount();
    const id = Number(eventId);
    if (!getUser() || pending.has(id)) return;
    const on = !wishlistHas(id);
    const token = epoch;
    writes++; mutationVersion++;
    pending.add(id);
    if (wishlistId !== null) setLocal(id, wishlistId, on);
    changed();
    try {
      await request(`/api/collections/wishlist/events/${id}`, {method:on ? 'PUT' : 'DELETE'});
    } catch (error) {
      if (token !== epoch) return;
      if (wishlistId !== null) setLocal(id, wishlistId, !on);
      notify(error.message || 'Your wishlist could not be updated. Please try again.');
    } finally {
      if (token === epoch) {
        writes--; mutationVersion++;
        pending.delete(id);
        changed();
        if (wishlistId === null && !writes) await refresh();
      }
    }
  }

  /** The collection picker: put an event in, or take it out of, one collection. */
  async function setInCollection(eventId, collectionId, on) {
    syncAccount();
    if (!getUser()) return false;
    const token = epoch;
    writes++; mutationVersion++;
    setLocal(eventId, collectionId, on);
    changed();
    try {
      await request(`/api/collections/${collectionId}/events/${Number(eventId)}`, {method:on ? 'PUT' : 'DELETE'});
      return token === epoch;
    } catch (error) {
      if (token === epoch) {
        setLocal(eventId, collectionId, !on);
        changed();
        notify(error.message || 'The collection could not be updated. Please try again.');
      }
      return false;
    } finally {
      if (token === epoch) {
        writes--; mutationVersion++; changed();
        if (wishlistId === null && !writes) await refresh();
      }
    }
  }

  /** Shows the current state on every ♡ button (call after drawing new cards). */
  function paint() {
    root.querySelectorAll('[data-bookmark]').forEach(button => {
      const on = wishlistHas(button.dataset.bookmark);
      const title = button.dataset.title || 'this event';
      button.setAttribute('aria-pressed', String(on));
      button.disabled = pending.has(Number(button.dataset.bookmark));
      button.classList.toggle('saved', on);
      if (button.classList.contains('bookmark-button')) {
        button.textContent = on ? '♥' : '♡';
        button.setAttribute('aria-label', on ? `Remove ${title} from your wishlist` : `Save ${title} to your wishlist`);
      } else {
        button.textContent = on ? '♥ Saved' : '♡ Bookmark';
      }
    });
  }

  return {
    refresh, reset, toggle, setInCollection, paint,
    isBookmarked: wishlistHas,
    collectionsFor: eventId => [...(saved.get(Number(eventId)) || [])],
    get collections() { return collections; },
    get wishlistId() { return wishlistId; },
  };
}
