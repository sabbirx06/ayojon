import {test} from 'node:test';
import assert from 'node:assert/strict';
import {Window} from 'happy-dom';

const window = new Window({url:'http://localhost/'});
globalThis.document = window.document;
globalThis.CustomEvent = window.CustomEvent;
const {createBookmarks} = await import('../../main/resources/static/assets/js/bookmarks.js');

const tick = async () => { for (let i = 0; i < 10; i++) await new Promise(resolve => setImmediate(resolve)); };
const later = () => { let resolve, reject; const promise = new Promise((a, b) => { resolve = a; reject = b; }); return {promise, resolve, reject}; };

function setup({saved = [{eventId:3, collectionIds:[100]}], user = {id:7}} = {}) {
  document.body.innerHTML = `
    <button class="bookmark-button" data-bookmark="3" data-title="Jazz Night">♡</button>
    <button class="bookmark-button" data-bookmark="4" data-title="Food Fest">♡</button>
    <button id="event-bookmark" data-bookmark="3" data-title="Jazz Night">♡ Bookmark</button>`;
  const calls = [];
  const notes = [];
  let handler = (path) => path === '/api/collections'
    ? [{id:100, name:'Wishlist', isPrivate:true, wishlist:true, eventCount:1}, {id:101, name:'Trips', isPrivate:false, wishlist:false, eventCount:0}]
    : path === '/api/collections/saved-events' ? saved : null;
  const state = {user};
  const store = createBookmarks({
    request: async (path, options) => { calls.push([path, options?.method || 'GET']); return handler(path, options); },
    getUser: () => state.user, notify: message => notes.push(message),
  });
  return {store, calls, notes, state, setHandler: next => { handler = next; }, $: s => document.querySelector(s)};
}

test('refresh shows saved events as ♥ on every button for them, others as ♡', async () => {
  const {store, $} = setup();
  await store.refresh();
  assert.equal($('[data-bookmark="3"]').textContent, '♥');
  assert.equal($('[data-bookmark="3"]').getAttribute('aria-pressed'), 'true');
  assert.equal($('[data-bookmark="3"]').getAttribute('aria-label'), 'Remove Jazz Night from your wishlist');
  assert.equal($('[data-bookmark="4"]').textContent, '♡');
  assert.equal($('#event-bookmark').textContent, '♥ Saved');
  assert.equal(store.wishlistId, 100);
  assert.deepEqual(store.collectionsFor(3), [100]);
});

test('♡ saves to the wishlist at once, and a double click sends only one request', async () => {
  const {store, calls, setHandler, $} = setup({saved:[]});
  await store.refresh();
  const answer = later();
  setHandler(() => answer.promise);
  store.toggle(4);
  store.toggle(4);
  assert.equal($('[data-bookmark="4"]').textContent, '♥', 'shown as saved straight away');
  assert.equal($('[data-bookmark="4"]').disabled, true, 'disabled while saving');
  answer.resolve(null); await tick();
  assert.deepEqual(calls.filter(([path]) => path.includes('/wishlist/')), [['/api/collections/wishlist/events/4', 'PUT']]);
  assert.equal($('[data-bookmark="4"]').disabled, false);
  assert.equal(store.isBookmarked(4), true);
});

test('♥ again removes it from the wishlist', async () => {
  const {store, calls} = setup();
  await store.refresh();
  await store.toggle(3);
  assert.deepEqual(calls.at(-1), ['/api/collections/wishlist/events/3', 'DELETE']);
  assert.equal(store.isBookmarked(3), false);
});

test('a failed save goes back to ♡ and explains why', async () => {
  const {store, notes, setHandler, $} = setup({saved:[]});
  await store.refresh();
  setHandler(() => { throw new Error('This event could not be found.'); });
  await store.toggle(4);
  assert.equal($('[data-bookmark="4"]').textContent, '♡');
  assert.equal(store.isBookmarked(4), false);
  assert.deepEqual(notes, ['This event could not be found.']);
});

test('logging out clears saves, and a response from before the logout is ignored', async () => {
  const {store, state, setHandler, $} = setup();
  const answer = later();
  setHandler(() => answer.promise);
  const pending = store.refresh();
  state.user = null;
  await store.refresh();
  answer.resolve([{id:100, name:'Wishlist', isPrivate:true, wishlist:true, eventCount:1}]);
  await pending; await tick();
  assert.equal(store.wishlistId, null);
  assert.equal($('[data-bookmark="3"]').textContent, '♡');
});

test('putting an event in a collection that fails is undone', async () => {
  const {store, setHandler, notes} = setup();
  await store.refresh();
  setHandler(() => { throw new Error('This collection could not be found.'); });
  assert.equal(await store.setInCollection(3, 101, true), false);
  assert.deepEqual(store.collectionsFor(3), [100]);
  assert.deepEqual(notes, ['This collection could not be found.']);
});

test('changes are announced so other parts of the page can update', async () => {
  const {store} = setup();
  let changes = 0;
  document.addEventListener('ayojon:bookmarkschange', () => changes++);
  await store.refresh();
  await store.toggle(3);
  assert.ok(changes >= 2);
});
