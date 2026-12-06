import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { Window } from 'happy-dom';

// Nora, F3: dispute reports from the event page.
const window = new Window({url:'http://localhost/'});
globalThis.document = window.document;
globalThis.CustomEvent = window.CustomEvent;
globalThis.location = window.location;
document.write(readFileSync('src/main/resources/static/index.html', 'utf8'));

const requests = [];
let mine = [];
let postResult = () => new Response(JSON.stringify({reportId:9, status:'PENDING', message:'Thank you. Your report was sent to the Ayojon admins for review.'}), {status:201});
globalThis.fetch = async (url, options = {}) => {
  requests.push({url, options});
  const json = (value, status = 200) => new Response(JSON.stringify(value), {status});
  if (url === '/api/auth/csrf') return json({headerName:'X-CSRF-TOKEN', token:'test-token'});
  if (url === '/api/disputes/mine') return json(mine);
  if (url === '/api/disputes' && options.method === 'POST') return postResult();
  throw new Error(`Unexpected request: ${url}`);
};

const disputes = await import('../../main/resources/static/assets/js/disputes.js');
const settle = () => new Promise(resolve => setTimeout(resolve, 5));
const $ = selector => document.querySelector(selector);
const form = $('#dispute-form');
const show = (id, title) => document.dispatchEvent(new CustomEvent('ayojon:eventshown', {detail:{event:{id, title}}}));
const openDialog = async () => { $('[data-dialog="dispute-modal"]').click(); await settle(); };
const fill = (reason, details) => { form.elements.reason.value = reason; form.elements.details.value = details; form.elements.details.dispatchEvent(new window.Event('input')); };
const submit = async () => { form.dispatchEvent(new window.Event('submit', {cancelable:true, bubbles:true})); await settle(); };
const posts = () => requests.filter(request => request.options.method === 'POST' && request.url === '/api/disputes');

test('the report form checks the reason and the length of the details', () => {
  assert.equal(disputes.validateReport({reason:'', details:'long enough details'}), 'Choose a reason for your report.');
  assert.match(disputes.validateReport({reason:'SPAM', details:'short'}), /10–1000 characters/);
  assert.match(disputes.validateReport({reason:'SPAM', details:'x'.repeat(1001)}), /10–1000 characters/);
  assert.match(disputes.validateReport({reason:'SPAM', details:'   short   '}), /10–1000 characters/);
  assert.equal(disputes.validateReport({reason:'SPAM', details:'This listing is a duplicate.'}), null);
});

test('the form offers the structured reasons the server accepts', () => {
  const options = [...form.elements.reason.options].map(option => option.value);
  assert.deepEqual(options, ['', 'SPAM', 'COUNTERFEIT', 'INACCURATE_VENUE', 'MISLEADING', 'SAFETY', 'OTHER']);
  assert.equal($('#dispute-fieldset').disabled, false, 'the form is no longer a disabled preview');
});

test('submitting sends the event, reason and trimmed details with the CSRF token, then closes and confirms', async () => {
  requests.length = 0;
  mine = [];
  show(5, 'Jazz Night');
  await openDialog();
  assert.equal($('#dispute-event-name').textContent, 'Jazz Night');
  assert.equal($('#dispute-history').hidden, true);

  fill('INACCURATE_VENUE', '  The venue is at Gulshan, not Dhanmondi.  ');
  assert.equal($('#dispute-count').textContent, String('  The venue is at Gulshan, not Dhanmondi.  '.length));
  await submit();

  assert.equal(posts().length, 1);
  const post = posts()[0];
  assert.equal(post.options.headers['X-CSRF-TOKEN'], 'test-token');
  assert.deepEqual(JSON.parse(post.options.body), {eventId:5, reason:'INACCURATE_VENUE', details:'The venue is at Gulshan, not Dhanmondi.'});
  assert.match($('#toast').textContent, /sent to the Ayojon admins/);
  assert.equal(form.elements.details.value, '', 'the form is cleared');
  assert.equal($('#dispute-submit').disabled, false);
});

test('an incomplete report is stopped before it is sent', async () => {
  requests.length = 0;
  show(5, 'Jazz Night');
  await openDialog();
  fill('', 'This listing is a duplicate of another one.');
  await submit();
  assert.equal($('#dispute-feedback').textContent, 'Choose a reason for your report.');
  fill('SPAM', 'too short');
  await submit();
  assert.match($('#dispute-feedback').textContent, /10–1000 characters/);
  assert.equal(posts().length, 0);
});

test('an open report on this event locks the form and lists the earlier reports', async () => {
  mine = [
    {reportId:4, eventId:5, reason:'Spam or duplicate listing', status:'PENDING', createdAt:'2026-12-05 09:30:00.5'},
    {reportId:2, eventId:99, reason:'Other', status:'PENDING', createdAt:'2026-12-01 09:30:00'},
    {reportId:1, eventId:5, reason:'Safety concern', status:'RESOLVED', createdAt:'2026-11-01 08:00:00'}
  ];
  show(5, 'Jazz Night');
  await openDialog();
  assert.equal($('#dispute-fieldset').disabled, true);
  assert.match($('#dispute-feedback').textContent, /already have an open report/);
  const items = [...document.querySelectorAll('#dispute-history-list li')].map(item => item.textContent.replace(/\s+/g, ' ').trim());
  assert.equal(items.length, 2, 'only reports for this event');
  assert.match(items[0], /Spam or duplicate listing.*Waiting for review.*5 Dec 2026/);
  assert.match(items[1], /Safety concern.*Resolved/);

  // Another event with no open report opens a usable form again.
  show(6, 'Book Fair');
  await openDialog();
  assert.equal($('#dispute-fieldset').disabled, false);
  assert.equal($('#dispute-history').hidden, true);
});

test('a server refusal is shown in the form and the dialog stays open', async () => {
  mine = [];
  show(7, 'Food Festival');
  await openDialog();
  postResult = () => new Response(JSON.stringify({message:'You can\'t report your own listing.'}), {status:403});
  fill('SPAM', 'This listing looks like a duplicate.');
  await submit();
  assert.equal($('#dispute-feedback').textContent, 'You can\'t report your own listing.');
  assert.equal(form.elements.details.value, 'This listing looks like a duplicate.', 'what the user typed is kept');
  assert.equal($('#dispute-submit').disabled, false);
});

test('without an event on screen the form cannot be sent', async () => {
  document.dispatchEvent(new CustomEvent('ayojon:viewchange', {detail:{view:'discover', params:new URLSearchParams()}}));
  await openDialog();
  assert.equal($('#dispute-fieldset').disabled, true);
  assert.match($('#dispute-feedback').textContent, /Open an event page/);
});
