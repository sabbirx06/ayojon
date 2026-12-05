import { api, escapeHtml, toast } from './shared.js';
import { eventCard, hideBrokenPosters } from './event-card.js';

/* --- VIEW: Saved page, collections and wishlist (Tasnia, Sprint 2, F9) ---
 * #saved                  the wishlist tab and the custom collections tab
 * #saved?collection=<id>  one collection (yours, or someone's public one, read-only)
 * Also the "Save to a collection" picker opened from the event detail page.
 */
export function createSavedPage({request = api, getUser, store, root = document, notify = toast,
                                  confirmAction = message => window.confirm(message)}) {
  const $ = selector => root.querySelector(selector);
  let epoch = 0;                // leaving the page or opening another collection makes older loads stale
  let showing = null;           // 'overview' or the id of the open collection
  let current = null;           // the open collection page (from the API)
  let editing = null;           // the collection being renamed, or null when creating
  let pickerEvent = null;       // the event the picker is saving
  let wishlistShown = false;    // the wishlist cards are on screen (not still loading)
  ['#saved-events-grid', '#collection-events-grid'].forEach(grid => hideBrokenPosters($(grid)));

  const plural = (count, word) => `${count} ${word}${count === 1 ? '' : 's'}`;
  const privacyText = collection => collection.isPrivate ? 'Private · only you can see it' : 'Public · anyone with the link can view it';

  function feedback(selector, title, message = '') {
    $(selector).innerHTML = `<h2>${escapeHtml(title)}</h2>${message ? `<p>${escapeHtml(message)}</p>` : ''}`;
    $(selector).hidden = false;
  }

  function openDialog(dialog) {
    if (typeof dialog.showModal === 'function' && !dialog.open) dialog.showModal();
    else dialog.setAttribute('open', '');
  }
  function closeDialog(dialog) {
    if (typeof dialog.close === 'function') dialog.close(); else dialog.removeAttribute('open');
  }

  // ---------------------------------------------------------------- cards

  function removeButton(eventId, collectionId, label = 'Remove') {
    return `<button class="btn btn-outline btn-sm card-remove" type="button"
      data-remove-event="${Number(eventId)}" data-from="${Number(collectionId)}">${escapeHtml(label)}</button>`;
  }

  /** In the wishlist the ♥ button removes; in a collection the owner gets a Remove button. */
  function savedCard(item, collection, owner) {
    const canRemove = owner && !collection.wishlist;
    if (!item.available) {
      return `
        <article class="event-card unavailable-card">
          <div class="event-card-body">
            <span class="event-category">No longer available</span>
            <h3>${escapeHtml(item.title)}</h3>
            <p class="muted small">This event was cancelled or unpublished, so its details are hidden.</p>
            ${owner ? removeButton(item.eventId, collection.id) : ''}
          </div>
        </article>`;
    }
    return eventCard(item.event, {footer:canRemove ? removeButton(item.eventId, collection.id, 'Remove from collection') : ''});
  }

  function collectionCard(collection) {
    return `
      <article class="collection-card" data-collection="${collection.id}">
        <h3><a class="card-link" href="#saved?collection=${collection.id}">${escapeHtml(collection.name)}</a></h3>
        <p class="muted small">${plural(collection.eventCount, 'event')} · ${collection.isPrivate ? '🔒 Private' : '🌐 Public'}</p>
        <div class="collection-card-actions">
          <button class="btn btn-outline btn-sm" type="button" data-rename="${collection.id}">Rename</button>
          <button class="btn btn-outline btn-sm" type="button" data-delete="${collection.id}">Delete</button>
        </div>
      </article>`;
  }

  // ---------------------------------------------------------------- overview: wishlist + collections

  function renderCollections() {
    const custom = store.collections.filter(collection => !collection.wishlist);
    $('#collections-grid').innerHTML = custom.map(collectionCard).join('');
    if (custom.length) $('#collections-feedback').hidden = true;
    else feedback('#collections-feedback', 'No collections yet', 'Group saved events your way, like “Weekend food spots” or “Concerts with friends”.');
  }

  function renderWishlist(page) {
    const items = page.events;
    $('#wishlist-count').textContent = items.length ? plural(items.length, 'saved event') : '';
    $('#saved-events-grid').innerHTML = items.map(item => savedCard(item, page.collection, true)).join('');
    if (items.length) $('#wishlist-feedback').hidden = true;
    else feedback('#wishlist-feedback', 'No saved events yet', 'Tap ♡ on any event to save it here.');
    wishlistShown = true;
    store.paint();
  }

  async function showOverview(token) {
    wishlistShown = false;
    $('#saved-overview').hidden = false;
    $('#saved-collection-page').hidden = true;
    $('#saved-events-grid').innerHTML = '';
    $('#wishlist-count').textContent = '';
    feedback('#wishlist-feedback', 'Loading your saved events…');
    await store.refresh();
    if (token !== epoch) return;
    renderCollections();
    if (store.wishlistId === null) {
      feedback('#wishlist-feedback', 'Your saved events could not be loaded.', 'Check your connection and try again.');
      return;
    }
    try {
      const page = await request(`/api/collections/${store.wishlistId}`);
      if (token !== epoch) return;
      renderWishlist(page);
    } catch (error) {
      if (token !== epoch) return;
      feedback('#wishlist-feedback', 'Your saved events could not be loaded.', error.message);
    }
  }

  // ---------------------------------------------------------------- one collection

  function renderCollectionPage(page) {
    current = page;
    const {collection, owner} = page;
    root.title = `${collection.name} — Ayojon`;
    $('#collection-title').textContent = collection.name;
    $('#collection-meta').textContent = owner
      ? `${plural(collection.eventCount, 'event')} · ${privacyText(collection)}`
      : `A public collection by ${page.ownerName} · ${plural(collection.eventCount, 'event')}`;
    $('#collection-actions').innerHTML = owner && !collection.wishlist ? `
      ${collection.isPrivate ? '' : `<button class="btn btn-outline btn-sm" type="button" data-copy-link="${collection.id}">Copy link</button>`}
      <button class="btn btn-outline btn-sm" type="button" data-rename="${collection.id}">Rename</button>
      <button class="btn btn-outline btn-sm" type="button" data-delete="${collection.id}">Delete</button>` : '';
    $('#collection-events-grid').innerHTML = page.events.map(item => savedCard(item, collection, owner)).join('');
    if (page.events.length) $('#collection-feedback').hidden = true;
    else feedback('#collection-feedback', 'This collection is empty.',
      owner ? 'Open an event and choose “Save to a collection” to add it here.' : '');
    store.paint();
  }

  async function showCollection(token, id) {
    current = null;
    $('#saved-overview').hidden = true;
    $('#saved-collection-page').hidden = false;
    $('#collection-title').textContent = 'Collection';
    $('#collection-meta').textContent = '';
    $('#collection-actions').innerHTML = '';
    $('#collection-events-grid').innerHTML = '';
    feedback('#collection-feedback', 'Loading collection…');
    try {
      const page = await request(`/api/collections/${id}`);
      if (token !== epoch) return;
      renderCollectionPage(page);
    } catch (error) {
      if (token !== epoch) return;
      feedback('#collection-feedback', 'This collection could not be shown.', error.message);
    }
  }

  // ---------------------------------------------------------------- navigation

  function show(params) {
    const token = ++epoch;
    if (!getUser()) return;
    const id = params?.get('collection');
    if (id && /^\d+$/.test(id)) {
      showing = Number(id);
      showCollection(token, id);
    } else {
      showing = 'overview';
      showOverview(token);
    }
  }

  function reload() {
    show(new URLSearchParams(showing === 'overview' || showing === null ? '' : `collection=${showing}`));
  }

  function leave() {
    epoch++;
    showing = null;
    current = null;
    wishlistShown = false;
  }

  /** After a ♡ change elsewhere on the page: drop un-saved cards from the wishlist and update counts. */
  function onBookmarksChange() {
    if (showing === 'overview') renderCollections();
    if (showing === 'overview' && wishlistShown) {
      $('#saved-events-grid').querySelectorAll('[data-bookmark]').forEach(button => {
        if (!store.isBookmarked(button.dataset.bookmark) && !button.disabled) button.closest('.event-card').remove();
      });
      const left = $('#saved-events-grid').children.length;
      $('#wishlist-count').textContent = left ? plural(left, 'saved event') : '';
      if (!left) feedback('#wishlist-feedback', 'No saved events yet', 'Tap ♡ on any event to save it here.');
    }
  }

  // ---------------------------------------------------------------- create, rename, delete

  function openForm(collection = null) {
    editing = collection;
    const form = $('#collection-form');
    $('#collection-form-title').textContent = collection ? 'Rename collection' : 'New collection';
    form.elements.name.value = collection ? collection.name : '';
    form.elements.isPrivate.checked = collection ? collection.isPrivate : false;
    $('#collection-form-error').textContent = '';
    openDialog($('#collection-form-dialog'));
    form.elements.name.focus();
  }

  async function submitForm() {
    const form = $('#collection-form');
    const body = JSON.stringify({name:form.elements.name.value, isPrivate:form.elements.isPrivate.checked});
    const submit = form.querySelector('[type=submit]');
    submit.disabled = true;
    $('#collection-form-error').textContent = '';
    try {
      const saved = editing
        ? await request(`/api/collections/${editing.id}`, {method:'PUT', headers:{'Content-Type':'application/json'}, body})
        : await request('/api/collections', {method:'POST', headers:{'Content-Type':'application/json'}, body});
      closeDialog($('#collection-form-dialog'));
      notify(editing ? 'Collection updated.' : `Created “${saved.name}”.`);
      editing = null;
      await store.refresh();
      if (showing !== null) reload();
    } catch (error) {
      $('#collection-form-error').textContent = error.message;
    } finally {
      submit.disabled = false;
    }
  }

  async function deleteCollection(collection) {
    if (!confirmAction(`Delete “${collection.name}”? The events stay saved anywhere else you saved them.`)) return;
    try {
      await request(`/api/collections/${collection.id}`, {method:'DELETE'});
      notify(`Deleted “${collection.name}”.`);
      await store.refresh();
      if (showing === collection.id) root.location.hash = 'saved';
      else if (showing !== null) reload();
    } catch (error) {
      notify(error.message);
    }
  }

  const findCollection = id => current?.collection.id === id ? current.collection : store.collections.find(item => item.id === id);

  $('#saved-view').addEventListener('click', async event => {
    const target = event.target.closest('[data-remove-event], [data-rename], [data-delete], [data-copy-link]');
    if (!target) return;
    event.preventDefault();
    if (target.dataset.removeEvent) {
      target.disabled = true;
      if (await store.setInCollection(target.dataset.removeEvent, Number(target.dataset.from), false)) reload();
      else target.disabled = false;
    } else if (target.dataset.rename) {
      openForm(findCollection(Number(target.dataset.rename)));
    } else if (target.dataset.delete) {
      deleteCollection(findCollection(Number(target.dataset.delete)));
    } else if (target.dataset.copyLink) {
      const link = `${root.location.origin}${root.location.pathname}#saved?collection=${target.dataset.copyLink}`;
      try {
        await root.defaultView.navigator.clipboard.writeText(link);
        notify('Link copied. Anyone with an Ayojon account can open it.');
      } catch {
        notify(`Share this link: ${link}`);
      }
    }
  });
  $('#new-collection').addEventListener('click', () => openForm());
  $('#collection-form').addEventListener('submit', event => {
    event.preventDefault();
    submitForm();
  });

  // ---------------------------------------------------------------- picker (event detail page)

  function renderPicker() {
    const inside = new Set(store.collectionsFor(pickerEvent.id));
    $('#collection-picker-list').innerHTML = store.collections.map(collection => `
      <label class="checkbox-label">
        <input type="checkbox" data-pick="${collection.id}" ${inside.has(collection.id) ? 'checked' : ''}>
        <span>${collection.wishlist ? '♡ ' : ''}${escapeHtml(collection.name)}
          <small class="muted">${collection.isPrivate ? 'Private' : 'Public'}</small></span>
      </label>`).join('') || '<p class="muted small">Loading your collections…</p>';
  }

  async function openPicker(event) {
    if (!event) return;
    pickerEvent = event;
    $('#collection-picker-event').textContent = event.title;
    $('#collection-picker-error').textContent = '';
    $('#collection-picker-new').reset();
    renderPicker();
    openDialog($('#collection-picker'));
    if (!store.collections.length) {
      await store.refresh();
      if (pickerEvent === event) renderPicker();
    }
  }

  $('#collection-picker-list').addEventListener('change', async event => {
    const box = event.target.closest('[data-pick]');
    if (!box || !pickerEvent) return;
    box.disabled = true;
    const ok = await store.setInCollection(pickerEvent.id, Number(box.dataset.pick), box.checked);
    if (!ok) box.checked = !box.checked;
    box.disabled = false;
  });

  $('#collection-picker-new').addEventListener('submit', async event => {
    event.preventDefault();
    const form = event.target;
    const forEvent = pickerEvent;
    const submit = form.querySelector('[type=submit]');
    submit.disabled = true;
    $('#collection-picker-error').textContent = '';
    try {
      const created = await request('/api/collections', {method:'POST', headers:{'Content-Type':'application/json'},
        body:JSON.stringify({name:form.elements.name.value, isPrivate:false})});
      await request(`/api/collections/${created.id}/events/${Number(forEvent.id)}`, {method:'PUT'});
      form.reset();
      notify(`Saved to “${created.name}”.`);
      await store.refresh();
      if (pickerEvent === forEvent) renderPicker();
    } catch (error) {
      $('#collection-picker-error').textContent = error.message;
    } finally {
      submit.disabled = false;
    }
  });

  return {show, leave, reload, openPicker, onBookmarksChange};
}
