/* F13 (Nora): calendar export.
     Planner page: download your saved events as .ics or .csv
     Event page:   "Add to calendar" opens Google Calendar, or downloads the event as .ics
   The server builds the files (CalendarController). */
import { $, api } from './shared.js';
import { safeUrl } from './event-format.js';

// ==================== Google Calendar link ====================

/** A link that opens Google Calendar with the event already filled in. */
export function googleCalendarUrl(event) {
  let end = event.endTime;
  if (!end || end <= event.startTime) end = oneHourAfter(event.startTime);

  const details = [];
  if (event.description?.trim()) details.push(event.description.trim().slice(0, 1000));
  const ticketUrl = safeUrl(event.ticketUrl);
  if (ticketUrl) details.push(`Tickets: ${ticketUrl}`);

  const params = new URLSearchParams({
    action: 'TEMPLATE',
    text: event.title,
    dates: `${googleTime(event.startTime)}/${googleTime(end)}`,
    ctz: 'Asia/Dhaka',
    location: [event.venueName, event.venueAddress].filter(Boolean).join(', '),
    details: details.join('\n\n'),
  });
  return `https://calendar.google.com/calendar/render?${params}`;
}

/** Turns "2026-11-20T15:00:00" into "20261120T150000". */
function googleTime(value) {
  return value.replace(/[-:]/g, '').slice(0, 15);
}

function oneHourAfter(value) {
  const oneHour = 60 * 60 * 1000;
  const later = new Date(Date.parse(`${value}Z`) + oneHour);
  return later.toISOString().slice(0, 19);
}

// ==================== Download a file ====================

/** For one event, for one collection, or (with neither) for all saved events. */
export function exportUrl({ format = 'ics', eventId, collectionId } = {}) {
  const params = new URLSearchParams({ format });
  if (eventId) params.set('eventId', eventId);
  else if (collectionId) params.set('collectionId', collectionId);
  return `/api/calendar/export?${params}`;
}

/**
 * Asks the server for the file and saves it. Returns the file name.
 * We use fetch and not a normal link, so an error can be shown on the page.
 * The tests replace saveFile.
 */
export async function downloadCalendar(options = {}, saveFile = saveInBrowser) {
  const format = options.format || 'ics';
  const response = await fetch(exportUrl({ ...options, format }), { cache: 'no-store' });
  if (!response.ok) throw await readError(response);

  const name = fileNameFrom(response.headers.get('Content-Disposition'), `ayojon-events.${format}`);
  saveFile(await response.blob(), name);
  return name;
}

async function readError(response) {
  let message = 'The calendar file could not be created. Please try again.';
  if (response.status === 401) message = 'Please log in to export events.';

  const answer = await response.json().catch(() => null); // null if the answer is not JSON
  const error = new Error(answer?.message || message);
  error.status = response.status;
  return error;
}

/** The server sends the name in a header like: attachment; filename="ayojon-event-12.ics" */
export function fileNameFrom(header, defaultName) {
  const match = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(header || '');
  return match ? decodeURIComponent(match[1]) : defaultName;
}

/** Browsers have no "save file" command, so we click an invisible download link. */
function saveInBrowser(file, name) {
  const url = URL.createObjectURL(file);
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000); // free the memory after the download started
}

// ==================== Planner page: the export menu ====================

const icsButton = $('#export-ics');
const csvButton = $('#export-csv');
const exportMessage = $('#export-feedback');
const exportHint = exportMessage.textContent; // the help text that is in index.html

async function exportSavedEvents(format) {
  icsButton.disabled = true;
  csvButton.disabled = true;
  exportMessage.textContent = 'Preparing your file…';
  try {
    const name = await downloadCalendar({ format, collectionId: $('#export-scope').value });
    exportMessage.textContent = `Downloaded ${name}. ${exportHint}`;
  } catch (error) {
    if (error.status === 401) location.hash = '#login';
    exportMessage.textContent = error.message;
  } finally {
    icsButton.disabled = false;
    csvButton.disabled = false;
  }
}

/** Fills the menu with the user's collections. The first option, "all events", is in index.html. */
async function loadCollections() {
  const select = $('#export-scope');
  const chosenBefore = select.value;
  try {
    const collections = await api('/api/collections');
    while (select.options.length > 1) select.remove(1); // keep only the first option
    for (const collection of collections) {
      const option = document.createElement('option');
      option.value = collection.id;
      option.textContent = `${collection.name} (${collection.eventCount})`;
      option.selected = option.value === chosenBefore;
      select.append(option);
    }
  } catch {
    // "All events" still works without the list.
  }
}

icsButton.addEventListener('click', () => exportSavedEvents('ics'));
csvButton.addEventListener('click', () => exportSavedEvents('csv'));

// ==================== Event page: Add to calendar ====================

let shownEvent = null; // the event that is open on the event page

function showCalendarButtons() {
  $('#event-calendar-feedback').textContent = '';
  const canExport = shownEvent !== null && !shownEvent.cancelled;
  $('#event-calendar').hidden = !canExport;
  if (canExport) $('#event-gcal-link').href = googleCalendarUrl(shownEvent);
}

async function exportShownEvent() {
  const event = shownEvent;
  const message = $('#event-calendar-feedback');
  message.textContent = 'Preparing your file…';
  try {
    const name = await downloadCalendar({ format: 'ics', eventId: event.id });
    if (event === shownEvent) message.textContent = `Downloaded ${name}.`;
  } catch (error) {
    if (error.status === 401) location.hash = '#login';
    if (event === shownEvent) message.textContent = error.message;
  }
}

$('#event-ics-btn').addEventListener('click', exportShownEvent);

// ==================== When the page changes ====================

/** event-detail.js sends this event after it has loaded an event. */
document.addEventListener('ayojon:eventshown', ({ detail }) => {
  shownEvent = detail.event;
  showCalendarButtons();
});

document.addEventListener('ayojon:viewchange', ({ detail }) => {
  shownEvent = null;
  showCalendarButtons();
  if (detail.view === 'planner') {
    exportMessage.textContent = exportHint;
    loadCollections();
  }
});
