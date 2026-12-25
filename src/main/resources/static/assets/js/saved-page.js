/* F9 (Tasnia): the Saved page and the "Save to a collection" window.
     #saved                 the wishlist and the list of collections
     #saved?collection=5    one collection (your own, or someone else's public one)
   The data about saved events lives in bookmarks.js, called "store" here. */
import { api, escapeHtml, toast } from './shared.js';
import { eventCard, hideBrokenPosters } from './event-card.js';

const JSON_HEADERS = { 'Content-Type': 'application/json' };

/** The tests replace request, root, notify and confirmAction. */
export function createSavedPage({
  request = api,
  getUser,
  store,
  root = document,
  notify = toast,
  confirmAction = (message) => window.confirm(message),
}) {
  const $ = (selector) => root.querySelector(selector);

  let visitNumber = 0; // changes on every visit; answers from an older visit are ignored
  let shownPage = null; // null, 'overview', or the id of the open collection
  let openCollection = null; // the open collection, after it has loaded
  let editedCollection = null; // the collection being renamed, or null for a new one
  let pickerEvent = null; // the event in the "Save to a collection" window
  let wishlistLoaded = false;

  // ==================== Open and leave the page ====================

  function show(params) {
    visitNumber++;
    if (!getUser()) return;

    const collectionId = Number(params.get('collection'));
    if (collectionId) {
      shownPage = collectionId;
      showCollection(collectionId);
    } else {
      shownPage = 'overview';
      showOverview();
    }
  }

  /** Loads the page that is open now again. */
  function reload() {
    if (shownPage === null) return;
    const isCollection = shownPage !== 'overview';
    show(new URLSearchParams(isCollection ? { collection: shownPage } : {}));
  }

  function leave() {
    visitNumber++;
    shownPage = null;
    openCollection = null;
    wishlistLoaded = false;
  }

  // ==================== Page 1: the wishlist and the list of collections ====================

  async function showOverview() {
    const thisVisit = visitNumber;
    wishlistLoaded = false;
    $('#saved-overview').hidden = false;
    $('#saved-collection-page').hidden = true;
    $('#saved-events-grid').innerHTML = '';
    $('#wishlist-count').textContent = '';
    showMessage('#wishlist-feedback', 'Loading your saved events…');

    await store.refresh();
    if (thisVisit !== visitNumber) return;
    showCollectionList();

    try {
      if (store.wishlistId === null) throw new Error('Check your connection and try again.');
      const page = await request(`/api/collections/${store.wishlistId}`);
      if (thisVisit !== visitNumber) return;
      showWishlist(page);
    } catch (error) {
      if (thisVisit !== visitNumber) return;
      showMessage('#wishlist-feedback', 'Your saved events could not be loaded.', error.message);
    }
  }

  function showWishlist(page) {
    const cards = page.events.map((item) => savedCard(item, page.collection, true));
    $('#saved-events-grid').innerHTML = cards.join('');
    wishlistLoaded = true;
    updateWishlistCount();
    store.paint();
  }

  function updateWishlistCount() {
    const count = $('#saved-events-grid').children.length;
    $('#wishlist-count').textContent = count > 0 ? countText(count, 'saved event') : '';
    $('#wishlist-feedback').hidden = count > 0;
    if (count === 0) {
      showMessage(
        '#wishlist-feedback',
        'No saved events yet',
        'Tap ♡ on any event to save it here.',
      );
    }
  }

  function showCollectionList() {
    const collections = store.collections.filter((collection) => !collection.wishlist);
    $('#collections-grid').innerHTML = collections.map(collectionCard).join('');
    $('#collections-feedback').hidden = collections.length > 0;
    if (collections.length === 0) {
      showMessage(
        '#collections-feedback',
        'No collections yet',
        'Group saved events your way, like “Weekend food spots” or “Concerts with friends”.',
      );
    }
  }

  /** Runs after every ♡ click: removes the cards that are no longer saved and updates the counts. */
  function onBookmarksChange() {
    if (shownPage !== 'overview') return;
    showCollectionList();
    if (!wishlistLoaded) return;

    for (const heart of $('#saved-events-grid').querySelectorAll('[data-bookmark]')) {
      const isRemoved = !store.isBookmarked(heart.dataset.bookmark) && !heart.disabled;
      if (isRemoved) heart.closest('.event-card').remove();
    }
    updateWishlistCount();
  }

  // ==================== Page 2: one collection ====================

  async function showCollection(collectionId) {
    const thisVisit = visitNumber;
    openCollection = null;
    $('#saved-overview').hidden = true;
    $('#saved-collection-page').hidden = false;
    $('#collection-title').textContent = 'Collection';
    $('#collection-meta').textContent = '';
    $('#collection-actions').innerHTML = '';
    $('#collection-events-grid').innerHTML = '';
    showMessage('#collection-feedback', 'Loading collection…');

    try {
      const page = await request(`/api/collections/${collectionId}`);
      if (thisVisit !== visitNumber) return;
      fillCollectionPage(page);
    } catch (error) {
      if (thisVisit !== visitNumber) return;
      showMessage('#collection-feedback', 'This collection could not be shown.', error.message);
    }
  }

  function fillCollectionPage(page) {
    const collection = page.collection;
    const isMine = page.owner;
    openCollection = collection;

    root.title = `${collection.name} | Ayojon`;
    $('#collection-title').textContent = collection.name;

    const count = countText(collection.eventCount, 'event');
    if (!isMine) {
      $('#collection-meta').textContent = `A public collection by ${page.ownerName} · ${count}`;
    } else if (collection.isPrivate) {
      $('#collection-meta').textContent = `${count} · Private · only you can see it`;
    } else {
      $('#collection-meta').textContent = `${count} · Public · anyone with the link can view it`;
    }

    let buttons = '';
    if (isMine && !collection.wishlist) {
      if (!collection.isPrivate) {
        buttons += `<button class="btn btn-outline btn-sm" type="button" data-copy-link="${collection.id}">Copy link</button>`;
      }
      buttons += editButtons(collection);
    }
    $('#collection-actions').innerHTML = buttons;

    const cards = page.events.map((item) => savedCard(item, collection, isMine));
    $('#collection-events-grid').innerHTML = cards.join('');
    $('#collection-feedback').hidden = page.events.length > 0;
    if (page.events.length === 0) {
      const hint = 'Open an event and choose “Save to a collection” to add it here.';
      showMessage('#collection-feedback', 'This collection is empty.', isMine ? hint : '');
    }
    store.paint();
  }

  // ==================== Cards ====================

  /** In the wishlist the ♥ removes an event. In other collections there is a Remove button. */
  function savedCard(item, collection, isMine) {
    if (!item.available) {
      return `
        <article class="event-card unavailable-card">
          <div class="event-card-body">
            <span class="event-category">No longer available</span>
            <h3>${escapeHtml(item.title)}</h3>
            <p class="muted small">This event was cancelled or unpublished, so its details are hidden.</p>
            ${isMine ? removeButton(item, collection, 'Remove') : ''}
          </div>
        </article>`;
    }

    const needsButton = isMine && !collection.wishlist;
    return eventCard(item.event, {
      footer: needsButton ? removeButton(item, collection, 'Remove from collection') : '',
    });
  }

  function removeButton(item, collection, label) {
    return `
      <button class="btn btn-outline btn-sm card-remove" type="button"
        data-remove-event="${item.eventId}" data-from="${collection.id}">${label}</button>`;
  }

  function collectionCard(collection) {
    return `
      <article class="collection-card" data-collection="${collection.id}">
        <h3><a class="card-link" href="#saved?collection=${collection.id}">${escapeHtml(collection.name)}</a></h3>
        <p class="muted small">
          ${countText(collection.eventCount, 'event')} · ${collection.isPrivate ? '🔒 Private' : '🌐 Public'}
        </p>
        <div class="collection-card-actions">${editButtons(collection)}</div>
      </article>`;
  }

  function editButtons(collection) {
    return `
      <button class="btn btn-outline btn-sm" type="button" data-rename="${collection.id}">Rename</button>
      <button class="btn btn-outline btn-sm" type="button" data-delete="${collection.id}">Delete</button>`;
  }

  // ==================== Create, rename and delete a collection ====================

  /** Without a collection, the form creates a new one. */
  function openForm(collection = null) {
    editedCollection = collection;
    const fields = $('#collection-form').elements;
    $('#collection-form-title').textContent = collection ? 'Rename collection' : 'New collection';
    fields.name.value = collection ? collection.name : '';
    fields.isPrivate.checked = collection ? collection.isPrivate : false;
    $('#collection-form-error').textContent = '';
    $('#collection-form-dialog').showModal();
    fields.name.focus();
  }

  async function submitForm(event) {
    event.preventDefault(); // stop the browser from reloading the page
    const form = $('#collection-form');
    const button = form.querySelector('[type=submit]');
    button.disabled = true;
    $('#collection-form-error').textContent = '';

    try {
      const url = editedCollection ? `/api/collections/${editedCollection.id}` : '/api/collections';
      const saved = await request(url, {
        method: editedCollection ? 'PUT' : 'POST',
        headers: JSON_HEADERS,
        body: JSON.stringify({
          name: form.elements.name.value,
          isPrivate: form.elements.isPrivate.checked,
        }),
      });
      $('#collection-form-dialog').close();
      notify(editedCollection ? 'Collection updated.' : `Created “${saved.name}”.`);
      await store.refresh();
      reload();
    } catch (error) {
      $('#collection-form-error').textContent = error.message;
    } finally {
      button.disabled = false;
    }
  }

  async function deleteCollection(collection) {
    const question = `Delete “${collection.name}”? The events stay saved anywhere else you saved them.`;
    if (!confirmAction(question)) return;

    try {
      await request(`/api/collections/${collection.id}`, { method: 'DELETE' });
      notify(`Deleted “${collection.name}”.`);
      await store.refresh();
      if (shownPage === collection.id) root.location.hash = 'saved';
      else reload();
    } catch (error) {
      notify(error.message);
    }
  }

  async function removeFromCollection(button) {
    button.disabled = true;
    const collectionId = Number(button.dataset.from);
    const removed = await store.setInCollection(button.dataset.removeEvent, collectionId, false);
    if (removed) reload();
    else button.disabled = false;
  }

  async function copyLink(collectionId) {
    const page = root.location.origin + root.location.pathname;
    const link = `${page}#saved?collection=${collectionId}`;
    try {
      await root.defaultView.navigator.clipboard.writeText(link);
      notify('Link copied. Anyone with an Ayojon account can open it.');
    } catch {
      notify(`Share this link: ${link}`);
    }
  }

  function findCollection(id) {
    if (openCollection?.id === id) return openCollection;
    return store.collections.find((collection) => collection.id === id);
  }

  // ==================== The "Save to a collection" window ====================

  async function openPicker(event) {
    if (!event) return;
    pickerEvent = event;
    $('#collection-picker-event').textContent = event.title;
    $('#collection-picker-error').textContent = '';
    $('#collection-picker-new').reset();
    showPickerList();
    $('#collection-picker').showModal();

    if (store.collections.length === 0) {
      await store.refresh();
      showPickerList();
    }
  }

  function showPickerList() {
    const chosenIds = store.collectionsFor(pickerEvent.id);
    let html = '';
    for (const collection of store.collections) {
      const checked = chosenIds.includes(collection.id) ? 'checked' : '';
      const heart = collection.wishlist ? '♡ ' : '';
      html += `
        <label class="checkbox-label">
          <input type="checkbox" data-pick="${collection.id}" ${checked}>
          <span>${heart}${escapeHtml(collection.name)}
            <small class="muted">${collection.isPrivate ? 'Private' : 'Public'}</small></span>
        </label>`;
    }
    $('#collection-picker-list').innerHTML =
      html || '<p class="muted small">Loading your collections…</p>';
  }

  async function changePick(event) {
    const box = event.target.closest('[data-pick]');
    if (!box) return;
    box.disabled = true;
    const saved = await store.setInCollection(
      pickerEvent.id,
      Number(box.dataset.pick),
      box.checked,
    );
    if (!saved) box.checked = !box.checked; // undo the tick
    box.disabled = false;
  }

  /** Creates a new collection and puts the event in it. */
  async function createFromPicker(submitEvent) {
    submitEvent.preventDefault();
    const form = $('#collection-picker-new');
    const button = form.querySelector('[type=submit]');
    const eventId = pickerEvent.id; // the user may open another event while we wait
    button.disabled = true;
    $('#collection-picker-error').textContent = '';

    try {
      const created = await request('/api/collections', {
        method: 'POST',
        headers: JSON_HEADERS,
        body: JSON.stringify({ name: form.elements.name.value, isPrivate: false }),
      });
      await request(`/api/collections/${created.id}/events/${eventId}`, { method: 'PUT' });
      form.reset();
      notify(`Saved to “${created.name}”.`);
      await store.refresh();
      showPickerList();
    } catch (error) {
      $('#collection-picker-error').textContent = error.message;
    } finally {
      button.disabled = false;
    }
  }

  // ==================== Small helpers ====================

  function countText(count, word) {
    return count === 1 ? `1 ${word}` : `${count} ${word}s`;
  }

  function showMessage(selector, title, text = '') {
    const box = $(selector);
    box.innerHTML = `<h2>${escapeHtml(title)}</h2>`;
    if (text) box.innerHTML += `<p>${escapeHtml(text)}</p>`;
    box.hidden = false;
  }

  // ==================== Buttons ====================

  // One listener for all buttons on the page, because the cards are added later.
  $('#saved-view').addEventListener('click', (event) => {
    const button = event.target.closest('button');
    if (!button) return;
    const { removeEvent, rename, delete: deleteId, copyLink: linkId } = button.dataset;

    if (removeEvent) removeFromCollection(button);
    if (rename) openForm(findCollection(Number(rename)));
    if (deleteId) deleteCollection(findCollection(Number(deleteId)));
    if (linkId) copyLink(linkId);
  });

  $('#new-collection').addEventListener('click', () => openForm());
  $('#collection-form').addEventListener('submit', submitForm);
  $('#collection-picker-list').addEventListener('change', changePick);
  $('#collection-picker-new').addEventListener('submit', createFromPicker);
  hideBrokenPosters($('#saved-events-grid'));
  hideBrokenPosters($('#collection-events-grid'));

  return { show, leave, reload, openPicker, onBookmarksChange };
}
