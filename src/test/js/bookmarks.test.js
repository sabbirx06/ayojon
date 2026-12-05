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

test('refresh during a pending save preserves optimistic state and the button becomes usable', async () => {
  const {store,setHandler,$}=setup({saved:[]}); await store.refresh();
  const save=later();
  setHandler((path,options)=>options?.method==='PUT'?save.promise:path==='/api/collections'?store.collections:[]);
  const pending=store.toggle(4);
  await store.refresh();
  save.resolve(null);await pending;
  assert.equal(store.isBookmarked(4),true);
  assert.equal($('[data-bookmark="4"]').disabled,false);
});

test('an older refresh cannot overwrite a save that completed while it was loading', async () => {
  const {store,setHandler}=setup({saved:[]}); await store.refresh();
  const refs=later();
  setHandler((path,options)=>options?.method==='PUT'?null:path==='/api/collections'?store.collections:refs.promise);
  const refreshing=store.refresh();
  await store.toggle(4);
  refs.resolve([]);await refreshing;
  assert.equal(store.isBookmarked(4),true);
});

test('completion from an old session cannot clear the new sessions pending save', async () => {
  const {store,state,setHandler,$}=setup({saved:[]}); await store.refresh();
  const old=later(),current=later(); let writes=0;
  const list=store.collections;
  setHandler((path,options)=>options?.method==='PUT'?(++writes===1?old.promise:current.promise):path==='/api/collections'?list:[]);
  const previous=store.toggle(4);
  state.user={id:8}; await store.refresh();
  const next=store.toggle(4);
  old.resolve(null);await previous;
  assert.equal($('[data-bookmark="4"]').disabled,true);
  current.resolve(null);await next;
  assert.equal($('[data-bookmark="4"]').disabled,false);
  assert.equal(store.isBookmarked(4),true);
});

test('first save reconciles the wishlist created by the server', async () => {
  const {store,setHandler}=setup({saved:[]});
  setHandler((path,options)=>options?.method==='PUT'?null:path==='/api/collections'?
    [{id:100,name:'Wishlist',wishlist:true,eventCount:1}]:[{eventId:4,collectionIds:[100]}]);
  await store.toggle(4);
  assert.equal(store.wishlistId,100);
  assert.equal(store.isBookmarked(4),true);
});

test('refresh cannot overwrite a pending custom-collection edit', async () => {
  const {store,setHandler}=setup({saved:[]});await store.refresh();
  const write=later();
  setHandler((path,options)=>options?.method==='PUT'?write.promise:path==='/api/collections'?store.collections:[]);
  const pending=store.setInCollection(4,101,true);
  await store.refresh();write.resolve(null);await pending;
  assert.deepEqual(store.collectionsFor(4),[101]);
});

test('the last custom-collection write reconciles an overlapping first wishlist save', async () => {
  const {store,setHandler}=setup({saved:[]});
  const wishlist=later(),custom=later();
  setHandler((path,options)=>options?.method==='PUT'?(path.includes('/wishlist/')?wishlist.promise:custom.promise):
    path==='/api/collections'?[{id:100,name:'Wishlist',wishlist:true,eventCount:1},{id:101,name:'Trips',wishlist:false,eventCount:1}]:
    [{eventId:1,collectionIds:[100]},{eventId:2,collectionIds:[101]}]);
  const saving=store.toggle(1),editing=store.setInCollection(2,101,true);
  wishlist.resolve(null);await saving;
  custom.resolve(null);await editing;
  assert.equal(store.wishlistId,100);
  assert.equal(store.isBookmarked(1),true);
});

test('changes are announced so other parts of the page can update', async () => {
  const {store} = setup();
  let changes = 0;
  document.addEventListener('ayojon:bookmarkschange', () => changes++);
  await store.refresh();
  await store.toggle(3);
  assert.ok(changes >= 2);
});
