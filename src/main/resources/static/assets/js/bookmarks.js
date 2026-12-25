/* F9 (Tasnia): remembers which events the user saved, and keeps every ♡ button correct.
   A ♡ button is any button with data-bookmark="<event id>".

   A click changes the ♡ at once and then tells the server. If the server says no, it changes back. */
import { api, toast } from './shared.js';

/** The tests replace request, notify and root. */
export function createBookmarks({ request = api, getUser, notify = toast, root = document }) {
  let saved = new Map(); // event id -> Set of the collection ids it is in
  let collections = []; // the user's collections, wishlist first
  let wishlistId = null;

  let runningSaves = 0; // saves the server has not answered yet
  const busyEvents = new Set(); // events whose ♡ is being saved

  // Answers can arrive late. These two numbers tell us if an answer is still useful:
  let dataVersion = 0; // changes with every load and every save
  let session = 0; // changes when another user logs in
  let userId = getUser()?.id ?? null;

  // ==================== Loading ====================

  /** Loads the user's collections and saved events from the server. */
  async function refresh() {
    if (!getUser()) {
      reset();
      return;
    }
    resetIfUserChanged();
    if (runningSaves > 0) return; // the server does not know our newest click yet

    dataVersion++;
    const thisVersion = dataVersion;
    try {
      const [newCollections, savedEvents] = await Promise.all([
        request('/api/collections'),
        request('/api/collections/saved-events'),
      ]);
      if (thisVersion !== dataVersion) return; // something changed while we waited

      collections = newCollections;
      wishlistId = collections.find((collection) => collection.wishlist)?.id ?? null;
      saved = new Map();
      for (const item of savedEvents) {
        saved.set(item.eventId, new Set(item.collectionIds));
      }
      announceChange();
    } catch {
      // The buttons still work. The next click or page visit tries again.
    }
  }

  /** Forgets everything, for example after a logout. */
  function reset() {
    session++;
    dataVersion++;
    userId = getUser()?.id ?? null;
    runningSaves = 0;
    busyEvents.clear();
    saved = new Map();
    collections = [];
    wishlistId = null;
    announceChange();
  }

  function resetIfUserChanged() {
    const currentId = getUser()?.id ?? null;
    if (currentId !== userId) reset();
  }

  // ==================== Saving ====================

  /** A click on ♡: saves the event to the wishlist, or removes it. */
  async function toggle(eventId) {
    resetIfUserChanged();
    const id = Number(eventId);
    if (!getUser() || busyEvents.has(id)) return;

    busyEvents.add(id);
    await save({
      eventId: id,
      collectionId: wishlistId,
      add: !isBookmarked(id),
      url: `/api/collections/wishlist/events/${id}`,
      errorText: 'Your wishlist could not be updated. Please try again.',
    });
  }

  /** The "Save to a collection" window: adds an event to one collection, or removes it. */
  async function setInCollection(eventId, collectionId, add) {
    resetIfUserChanged();
    if (!getUser()) return false;
    return save({
      eventId: Number(eventId),
      collectionId,
      add,
      url: `/api/collections/${collectionId}/events/${Number(eventId)}`,
      errorText: 'The collection could not be updated. Please try again.',
    });
  }

  /** Changes the page first, then the server. Returns true if the server accepted it. */
  async function save({ eventId, collectionId, add, url, errorText }) {
    const thisSession = session;
    let accepted = false;
    let problem = null;

    runningSaves++;
    dataVersion++;
    changeLocally(eventId, collectionId, add);
    announceChange();

    try {
      await request(url, { method: add ? 'PUT' : 'DELETE' });
      accepted = true;
    } catch (error) {
      problem = error;
    }
    if (thisSession !== session) return false; // another user is logged in now

    if (problem) {
      changeLocally(eventId, collectionId, !add); // undo
      notify(problem.message || errorText);
    }
    runningSaves--;
    dataVersion++;
    busyEvents.delete(eventId);
    announceChange();

    // The very first save creates the wishlist on the server, so load its id.
    if (wishlistId === null && runningSaves === 0) await refresh();
    return accepted;
  }

  /** Changes only our copy in the browser. */
  function changeLocally(eventId, collectionId, add) {
    if (collectionId === null) return; // the wishlist is not loaded yet

    const collectionIds = saved.get(eventId) || new Set();
    if (add) collectionIds.add(collectionId);
    else collectionIds.delete(collectionId);
    saved.set(eventId, collectionIds);

    const collection = collections.find((item) => item.id === collectionId);
    if (collection) collection.eventCount += add ? 1 : -1;
  }

  // ==================== Showing ====================

  function isBookmarked(eventId) {
    const collectionIds = saved.get(Number(eventId));
    return Boolean(collectionIds && collectionIds.has(wishlistId));
  }

  function collectionsFor(eventId) {
    return [...(saved.get(Number(eventId)) || [])];
  }

  /** Updates the buttons and tells the other pages. */
  function announceChange() {
    paint();
    root.dispatchEvent(new CustomEvent('ayojon:bookmarkschange'));
  }

  /** Sets every ♡ button on the page to the right state. Call it after adding new cards. */
  function paint() {
    for (const button of root.querySelectorAll('[data-bookmark]')) {
      const isSaved = isBookmarked(button.dataset.bookmark);
      const title = button.dataset.title || 'this event';

      button.disabled = busyEvents.has(Number(button.dataset.bookmark));
      button.classList.toggle('saved', isSaved);
      button.setAttribute('aria-pressed', String(isSaved));

      const isHeartOnCard = button.classList.contains('bookmark-button');
      if (isHeartOnCard) {
        button.textContent = isSaved ? '♥' : '♡';
        const label = isSaved
          ? `Remove ${title} from your wishlist`
          : `Save ${title} to your wishlist`;
        button.setAttribute('aria-label', label);
      } else {
        button.textContent = isSaved ? '♥ Saved' : '♡ Bookmark';
      }
    }
  }

  return {
    refresh,
    reset,
    toggle,
    setInCollection,
    paint,
    isBookmarked,
    collectionsFor,
    get collections() {
      return collections;
    },
    get wishlistId() {
      return wishlistId;
    },
  };
}
