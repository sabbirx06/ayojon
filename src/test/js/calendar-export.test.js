import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { Window } from 'happy-dom';

// Nora, F2: calendar export. The page and modules are loaded once; each test runs against the same DOM.
const window = new Window({url:'http://localhost/'});
globalThis.document = window.document;
globalThis.CustomEvent = window.CustomEvent;
globalThis.location = window.location;
document.write(readFileSync('src/main/resources/static/index.html', 'utf8'));

const requests = [];
let responder = () => new Response('{}');
globalThis.fetch = async (url, options = {}) => {
  requests.push({url, options});
  return responder(url, options);
};
const downloads = [];
window.HTMLAnchorElement.prototype.click = function () { downloads.push({name:this.download, href:this.href}); };

const calendar = await import('../../main/resources/static/assets/js/calendar-export.js');
const settle = () => new Promise(resolve => setTimeout(resolve, 5));
const $ = selector => document.querySelector(selector);
const show = event => document.dispatchEvent(new CustomEvent('ayojon:eventshown', {detail:{event}}));
const navigate = view => document.dispatchEvent(new CustomEvent('ayojon:viewchange', {detail:{view, params:new URLSearchParams()}}));
const file = (body, name, type) => new Response(body, {headers:{'Content-Type':type, 'Content-Disposition':`attachment; filename="${name}"`}});

const jazz = {id:12, title:'Jazz Night & Friends', description:'Live music.', venueName:'Army Stadium', venueAddress:'Dhaka Cantonment',
  startTime:'2026-11-20T15:00:00', endTime:'2026-11-20T18:30:00', ticketUrl:'https://tickets.example.com/jazz', cancelled:false};

test('the Google Calendar link carries Dhaka local times, the place and the ticket link', () => {
  const url = new URL(calendar.googleCalendarUrl(jazz));
  assert.equal(url.origin + url.pathname, 'https://calendar.google.com/calendar/render');
  assert.equal(url.searchParams.get('action'), 'TEMPLATE');
  assert.equal(url.searchParams.get('text'), 'Jazz Night & Friends');
  assert.equal(url.searchParams.get('dates'), '20261120T150000/20261120T183000');
  assert.equal(url.searchParams.get('ctz'), 'Asia/Dhaka');
  assert.equal(url.searchParams.get('location'), 'Army Stadium, Dhaka Cantonment');
  assert.equal(url.searchParams.get('details'), 'Live music.\n\nTickets: https://tickets.example.com/jazz');
});

test('an unsafe ticket link is left out and a bad end time becomes one hour', () => {
  const url = new URL(calendar.googleCalendarUrl({...jazz, ticketUrl:'javascript:alert(1)', endTime:'2026-11-20T14:00:00', description:''}));
  assert.equal(url.searchParams.get('details'), '');
  assert.equal(url.searchParams.get('dates'), '20261120T150000/20261120T160000');
});

test('export URLs pick one event, one collection, or everything', () => {
  assert.equal(calendar.exportUrl(), '/api/calendar/export?format=ics');
  assert.equal(calendar.exportUrl({format:'csv'}), '/api/calendar/export?format=csv');
  assert.equal(calendar.exportUrl({format:'ics', eventId:12}), '/api/calendar/export?format=ics&eventId=12');
  assert.equal(calendar.exportUrl({format:'csv', collectionId:5}), '/api/calendar/export?format=csv&collectionId=5');
  assert.equal(calendar.exportUrl({eventId:12, collectionId:5}), '/api/calendar/export?format=ics&eventId=12');
});

test('the file name comes from Content-Disposition, with a fallback', () => {
  assert.equal(calendar.fileNameFrom('attachment; filename="ayojon-saved-events.ics"', 'x.ics'), 'ayojon-saved-events.ics');
  assert.equal(calendar.fileNameFrom('attachment; filename=plain.csv', 'x.csv'), 'plain.csv');
  assert.equal(calendar.fileNameFrom(null, 'ayojon-events.ics'), 'ayojon-events.ics');
});

test('downloadCalendar saves the file and passes on the server message when there is nothing to export', async () => {
  requests.length = 0;
  responder = () => file('BEGIN:VCALENDAR', 'ayojon-saved-events.ics', 'text/calendar');
  const saved = [];
  const name = await calendar.downloadCalendar({format:'ics'}, (blob, fileName) => saved.push({blob, fileName}));
  assert.equal(name, 'ayojon-saved-events.ics');
  assert.equal(saved.length, 1);
  assert.equal(await saved[0].blob.text(), 'BEGIN:VCALENDAR');
  assert.equal(requests[0].url, '/api/calendar/export?format=ics');

  responder = () => new Response(JSON.stringify({message:'You have no upcoming saved events to export. Save an event first.'}), {status:404});
  await assert.rejects(calendar.downloadCalendar({format:'ics'}, () => assert.fail('nothing should be saved')),
    {message:'You have no upcoming saved events to export. Save an event first.', status:404});

  responder = () => new Response(null, {status:401});
  await assert.rejects(calendar.downloadCalendar({}, () => {}), {message:'Please log in to export events.', status:401});
});

test('the event page shows Add to calendar for a published event and hides it for a cancelled one', () => {
  show(jazz);
  assert.equal($('#event-calendar').hidden, false);
  const link = new URL($('#event-gcal-link').href);
  assert.equal(link.searchParams.get('text'), 'Jazz Night & Friends');
  show({...jazz, cancelled:true});
  assert.equal($('#event-calendar').hidden, true);
  show(jazz);
  navigate('discover');
  assert.equal($('#event-calendar').hidden, true);
});

test('the event page .ics button downloads that one event', async () => {
  show(jazz);
  requests.length = 0;
  downloads.length = 0;
  responder = () => file('BEGIN:VCALENDAR', 'ayojon-event-12.ics', 'text/calendar');
  $('#event-ics-btn').click();
  await settle();
  assert.equal(requests[0].url, '/api/calendar/export?format=ics&eventId=12');
  assert.equal(downloads[0].name, 'ayojon-event-12.ics');
  assert.match($('#event-calendar-feedback').textContent, /Downloaded ayojon-event-12\.ics/);
});

test('the planner menu lists the user\'s collections and exports the chosen one as CSV', async () => {
  requests.length = 0;
  downloads.length = 0;
  responder = url => url === '/api/collections'
    ? new Response(JSON.stringify([{id:1, name:'Wishlist', eventCount:3}, {id:5, name:'Weekend food', eventCount:2}]))
    : file('Subject,Start Date', 'ayojon-collection-5.csv', 'text/csv');
  navigate('planner');
  await settle();
  const options = [...$('#export-scope').options].map(option => [option.value, option.textContent]);
  assert.deepEqual(options, [['', 'All my saved upcoming events'], ['1', 'Wishlist (3)'], ['5', 'Weekend food (2)']]);

  $('#export-scope').value = '5';
  $('#export-csv').click();
  await settle();
  assert.equal(requests.at(-1).url, '/api/calendar/export?format=csv&collectionId=5');
  assert.equal(downloads[0].name, 'ayojon-collection-5.csv');
  assert.equal($('#export-csv').disabled, false);

  $('#export-scope').value = '';
  $('#export-ics').click();
  await settle();
  assert.equal(requests.at(-1).url, '/api/calendar/export?format=ics');
});

test('the planner menu shows the server message when the export fails', async () => {
  responder = () => new Response(JSON.stringify({message:'You have no upcoming saved events to export. Save an event first.'}), {status:404});
  $('#export-ics').click();
  await settle();
  assert.equal($('#export-feedback').textContent, 'You have no upcoming saved events to export. Save an event first.');
  assert.equal($('#export-ics').disabled, false);
});
