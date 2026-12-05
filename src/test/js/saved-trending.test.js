import {test, beforeEach} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {Window} from 'happy-dom';

// The real page, so the tests use the same ids and dialogs as the app.
const window = new Window({url:'http://localhost/'});
globalThis.document = window.document;
globalThis.CustomEvent = window.CustomEvent;
document.write(readFileSync('src/main/resources/static/index.html', 'utf8'));
const {createBookmarks} = await import('../../main/resources/static/assets/js/bookmarks.js');
const {createTrending} = await import('../../main/resources/static/assets/js/trending.js');
const {createSavedPage} = await import('../../main/resources/static/assets/js/saved-page.js');

const tick = async () => { for (let i = 0; i < 12; i++) await new Promise(resolve => setImmediate(resolve)); };
const $ = selector => document.querySelector(selector);
const later = () => { let resolve; const promise = new Promise(a => { resolve = a; }); return {promise, resolve}; };
const event = (id, title, extra = {}) => ({id, title, category:'Music', area:'Gulshan', venueName:'Hall',
  startTime:'2026-12-20T18:00:00', endTime:'2026-12-20T22:00:00', price:0, posterUrl:null, verified:false, ...extra});

// A fake server: routes[path] is a value, a function (options) => value, or a pending promise.
let routes;
let calls;
const request = async (path, options = {}) => {
  calls.push([options.method || 'GET', path, options.body ? JSON.parse(options.body) : undefined]);
  if (!(path in routes)) throw new Error(`Unexpected request: ${path}`);
  const route = routes[path];
  const value = typeof route === 'function' ? route(options) : route;
  if (value instanceof Error) throw value;
  return await value;
};
let notes;
const store = createBookmarks({request, getUser:() => ({id:7}), notify:message => notes.push(message)});
const trending = createTrending({request, onRendered:() => store.paint()});
const page = createSavedPage({request, getUser:() => ({id:7}), store, notify:message => notes.push(message), confirmAction:() => true});
const wishlist = {id:100, name:'Wishlist', isPrivate:true, wishlist:true, eventCount:2};
const trips = {id:101, name:'Trips', isPrivate:false, wishlist:false, eventCount:1};

beforeEach(() => {
  calls = [];
  notes = [];
  routes = {
    '/api/collections': [wishlist, trips],
    '/api/collections/saved-events': [{eventId:3, collectionIds:[100, 101]}],
  };
  page.leave();
  trending.cancel();
});

// ---------------------------------------------------------------- trending (F8)

test('trending shows ranked events with their weekly saves, as text not HTML', async () => {
  routes['/api/events/trending'] = [
    {rank:1, weeklySaves:4, event:event(3, 'Jazz <b>Night</b>')},
    {rank:2, weeklySaves:1, event:event(5, 'Food Fest')}];
  await store.refresh();
  await trending.load();
  const cards = document.querySelectorAll('#trending-events-grid .event-card');
  assert.equal(cards.length, 2);
  assert.equal(cards[0].querySelector('.rank-chip').textContent, '#1');
  assert.match(cards[0].textContent, /4 saves this week/);
  assert.match(cards[1].textContent, /1 save this week/);
  assert.equal(cards[0].querySelector('h3').textContent, 'Jazz <b>Night</b>');
  assert.equal(cards[0].querySelector('b'), null, 'titles are never inserted as HTML');
  assert.equal(cards[0].querySelector('[data-bookmark]').textContent, '♥', 'saved events show ♥');
  assert.equal($('#trending-feedback').hidden, true);
});

test('trending explains an empty week and a failed load', async () => {
  routes['/api/events/trending'] = [];
  await trending.load();
  assert.match($('#trending-feedback').textContent, /Nothing is trending yet/);
  routes['/api/events/trending'] = new Error('Server unavailable');
  await trending.load();
  assert.match($('#trending-feedback').textContent, /could not be loaded.*Server unavailable/s);
});

test('a trending answer that arrives after leaving the page is ignored', async () => {
  const answer = later();
  routes['/api/events/trending'] = answer.promise;
  const loading = trending.load();
  trending.cancel();
  answer.resolve([{rank:1, weeklySaves:9, event:event(8, 'Late Event')}]);
  await loading;
  assert.doesNotMatch($('#trending-events-grid').textContent, /Late Event/);
});

// ---------------------------------------------------------------- saved page (F9)

test('the Saved page lists the wishlist, unavailable events and custom collections', async () => {
  routes['/api/collections/100'] = {collection:wishlist, owner:true, ownerName:'Me', events:[
    {eventId:3, title:'Jazz Night', available:true, savedAt:'2026-11-20T10:00:00', event:event(3, 'Jazz Night')},
    {eventId:4, title:'Cancelled Fair', available:false, savedAt:'2026-11-19T10:00:00', event:null}]};
  page.show(new URLSearchParams());
  await tick();
  assert.equal($('#saved-overview').hidden, false);
  assert.match($('#wishlist-count').textContent, /2 saved events/);
  const cards = document.querySelectorAll('#saved-events-grid .event-card');
  assert.equal(cards[0].querySelector('h3').textContent.trim(), 'Jazz Night');
  assert.match(cards[1].textContent, /No longer available/);
  assert.ok(cards[1].querySelector('[data-remove-event="4"][data-from="100"]'), 'an unavailable event can still be removed');
  const collections = document.querySelectorAll('#collections-grid .collection-card');
  assert.equal(collections.length, 1, 'the wishlist is not listed as a custom collection');
  assert.match(collections[0].textContent, /Trips.*1 event.*Public/s);
});

test('♥ in the wishlist removes the card once the server agrees', async () => {
  routes['/api/collections/100'] = {collection:wishlist, owner:true, ownerName:'Me', events:[
    {eventId:3, title:'Jazz Night', available:true, savedAt:'2026-11-20T10:00:00', event:event(3, 'Jazz Night')}]};
  routes['/api/collections/wishlist/events/3'] = null;
  page.show(new URLSearchParams());
  await tick();
  await store.toggle(3);
  page.onBookmarksChange();
  assert.equal(document.querySelectorAll('#saved-events-grid .event-card').length, 0);
  assert.match($('#wishlist-feedback').textContent, /No saved events yet/);
});

test('a collection page lets the owner remove events and shows the title', async () => {
  let events = [{eventId:3, title:'Jazz Night', available:true, savedAt:'2026-11-20T10:00:00', event:event(3, 'Jazz Night')}];
  routes['/api/collections/101'] = () => ({collection:{...trips, eventCount:events.length}, owner:true, ownerName:'Me', events});
  routes['/api/collections/101/events/3'] = options => { if (options.method === 'DELETE') events = []; return null; };
  page.show(new URLSearchParams('collection=101'));
  await tick();
  assert.equal($('#saved-collection-page').hidden, false);
  assert.equal($('#collection-title').textContent, 'Trips');
  assert.equal(document.title, 'Trips — Ayojon');
  assert.match($('#collection-meta').textContent, /1 event · Public/);
  assert.ok($('#collection-actions [data-copy-link="101"]'), 'public collections can be shared');
  $('[data-remove-event="3"]').click();
  await tick();
  assert.deepEqual(calls.find(([method]) => method === 'DELETE'), ['DELETE', '/api/collections/101/events/3', undefined]);
  assert.match($('#collection-feedback').textContent, /This collection is empty/);
});

test("someone else's public collection is read-only", async () => {
  routes['/api/collections/200'] = {collection:{id:200, name:'Best concerts', isPrivate:false, wishlist:false, eventCount:1},
    owner:false, ownerName:'Ada', events:[{eventId:3, title:'Jazz Night', available:true, savedAt:null, event:event(3, 'Jazz Night')}]};
  page.show(new URLSearchParams('collection=200'));
  await tick();
  assert.match($('#collection-meta').textContent, /A public collection by Ada/);
  assert.equal($('#collection-actions').innerHTML.trim(), '');
  assert.equal(document.querySelectorAll('#collection-events-grid [data-remove-event]').length, 0);
  assert.ok($('#collection-events-grid [data-bookmark="3"]'), 'you can still save its events to your own wishlist');
});

test('a missing or private collection shows the server message', async () => {
  routes['/api/collections/555'] = new Error('This collection could not be found.');
  page.show(new URLSearchParams('collection=555'));
  await tick();
  assert.match($('#collection-feedback').textContent, /This collection could not be found\./);
});

test('a collection that loads after leaving the page is not shown', async () => {
  const answer = later();
  routes['/api/collections/101'] = answer.promise;
  page.show(new URLSearchParams('collection=101'));
  page.leave();
  document.title = 'Profile — Ayojon';
  answer.resolve({collection:trips, owner:true, ownerName:'Me', events:[]});
  await tick();
  assert.equal(document.title, 'Profile — Ayojon');
  assert.notEqual($('#collection-title').textContent, 'Trips');
});

test('creating a collection sends the name and shows the server error if it is taken', async () => {
  routes['/api/collections/100'] = {collection:wishlist, owner:true, ownerName:'Me', events:[]};
  page.show(new URLSearchParams());
  await tick();
  routes['/api/collections'] = options => options.method === 'POST'
    ? new Error('You already have a collection with this name.') : [wishlist, trips];
  $('#new-collection').click();
  $('#collection-form').elements.name.value = 'Trips';
  $('#collection-form').dispatchEvent(new window.Event('submit', {cancelable:true}));
  await tick();
  assert.deepEqual(calls.find(([method]) => method === 'POST'), ['POST', '/api/collections', {name:'Trips', isPrivate:false}]);
  assert.equal($('#collection-form-error').textContent, 'You already have a collection with this name.');
});

test('the picker ticks the collections an event is in and saves changes', async () => {
  await store.refresh();
  routes['/api/collections/101/events/3'] = new Error('This collection could not be found.');
  await page.openPicker({id:3, title:'Jazz Night'});
  const boxes = [...document.querySelectorAll('#collection-picker-list [data-pick]')];
  assert.deepEqual(boxes.map(box => [box.dataset.pick, box.checked]), [['100', true], ['101', true]]);
  boxes[1].checked = false;
  boxes[1].dispatchEvent(new window.Event('change', {bubbles:true}));
  await tick();
  assert.equal(boxes[1].checked, true, 'a failed change is undone');
  assert.deepEqual(notes, ['This collection could not be found.']);
});
