import { $, api } from './shared.js';
import { safeUrl } from './event-format.js';

/* --- VIEW: calendar export (Nora, Sprint 3, F2) ---
 * Planner: "Export to Calendar" downloads the user's saved upcoming events as .ics or CSV.
 * Event page: "Add to calendar" opens Google Calendar with the event filled in, or downloads its .ics.
 * Files come from GET /api/calendar/export (CalendarController), which needs the login session.
 */
const TIME_ZONE = 'Asia/Dhaka';
const EXPORT_NOTE = $('#export-feedback')?.textContent || '';

// The API sends Dhaka local times such as "2026-11-20T15:00:00"; Google wants "20261120T150000".
const compact = value => String(value).replace(/[-:]/g, '').slice(0, 15);

function plusOneHour(local) {
  return new Date(Date.parse(`${local}Z`) + 3600000).toISOString().slice(0, 19);
}

/** A Google Calendar "create event" link with the event's title, times (Dhaka time), place and details filled in. */
export function googleCalendarUrl(event) {
  const end = event.endTime && event.endTime > event.startTime ? event.endTime : plusOneHour(event.startTime);
  const details = [];
  if (event.description?.trim()) details.push(event.description.trim().slice(0, 1000));
  const tickets = safeUrl(event.ticketUrl);
  if (tickets) details.push(`Tickets: ${tickets}`);
  const params = new URLSearchParams({
    action: 'TEMPLATE',
    text: event.title,
    dates: `${compact(event.startTime)}/${compact(end)}`,
    ctz: TIME_ZONE,
    location: [event.venueName, event.venueAddress].filter(Boolean).join(', '),
    details: details.join('\n\n')
  });
  return `https://calendar.google.com/calendar/render?${params}`;
}

/** The download URL: one event, one collection, or (with neither) every saved upcoming event. */
export function exportUrl({format = 'ics', eventId, collectionId} = {}) {
  const params = new URLSearchParams({format});
  if (eventId) params.set('eventId', eventId);
  else if (collectionId) params.set('collectionId', collectionId);
  return `/api/calendar/export?${params}`;
}

/** The file name the server suggests in Content-Disposition, or the fallback. */
export function fileNameFrom(header, fallback) {
  const match = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(header || '');
  return match ? decodeURIComponent(match[1]) : fallback;
}

function saveBlob(blob, name) {
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

/**
 * Downloads a calendar file. A plain link would show a blank page for "nothing to export" or an expired
 * session, so the file is fetched first and the server's message is passed on as an Error.
 * `save` is only replaced in tests.
 */
export async function downloadCalendar(options = {}, save = saveBlob) {
  const format = options.format || 'ics';
  const response = await fetch(exportUrl({...options, format}), {cache: 'no-store'});
  if (!response.ok) {
    const body = await response.json().catch(() => null);
    throw Object.assign(new Error(body?.message || (response.status === 401
      ? 'Please log in to export events.'
      : 'The calendar file could not be created. Please try again.')), {status: response.status});
  }
  const name = fileNameFrom(response.headers.get('Content-Disposition'), `ayojon-events.${format}`);
  save(await response.blob(), name);
  return name;
}

/* --- Planner: export menu --- */
let exporting = false;

async function runExport(format) {
  if (exporting) return;
  exporting = true;
  const feedback = $('#export-feedback');
  const buttons = [$('#export-ics'), $('#export-csv')];
  buttons.forEach(button => button.disabled = true);
  feedback.textContent = 'Preparing your file…';
  try {
    const name = await downloadCalendar({format, collectionId: $('#export-scope').value || undefined});
    feedback.textContent = `Downloaded ${name}. ${EXPORT_NOTE}`;
  } catch (error) {
    if (error.status === 401) location.hash = '#login';
    feedback.textContent = error.message;
  } finally {
    exporting = false;
    buttons.forEach(button => button.disabled = false);
  }
}

// The scope list is the user's own collections, loaded each time the planner opens.
async function loadScopes() {
  const select = $('#export-scope');
  const chosen = select.value;
  try {
    const collections = await api('/api/collections');
    [...select.options].slice(1).forEach(option => option.remove()); // keep "All my saved upcoming events"
    for (const collection of collections) {
      const option = document.createElement('option');
      option.value = collection.id;
      option.textContent = `${collection.name} (${collection.eventCount})`;
      select.append(option);
    }
    if ([...select.options].some(option => option.value === chosen)) select.value = chosen;
  } catch {
    // The menu still exports "all saved events" without the list.
  }
}

$('#export-ics').addEventListener('click', () => runExport('ics'));
$('#export-csv').addEventListener('click', () => runExport('csv'));

/* --- Event page: Add to calendar --- */
let shown = null;

function renderEventLinks() {
  const box = $('#event-calendar');
  $('#event-calendar-feedback').textContent = '';
  // A cancelled event is not exported (the server only exports published events).
  box.hidden = !shown || Boolean(shown.cancelled);
  if (!box.hidden) $('#event-gcal-link').href = googleCalendarUrl(shown);
}

$('#event-ics-btn').addEventListener('click', async () => {
  const event = shown;
  if (!event) return;
  const feedback = $('#event-calendar-feedback');
  feedback.textContent = 'Preparing your file…';
  try {
    const name = await downloadCalendar({format: 'ics', eventId: event.id});
    if (shown === event) feedback.textContent = `Downloaded ${name}.`;
  } catch (error) {
    if (error.status === 401) { location.hash = '#login'; return; }
    if (shown === event) feedback.textContent = error.message;
  }
});

document.addEventListener('ayojon:eventshown', ({detail}) => {
  shown = detail.event;
  renderEventLinks();
});

document.addEventListener('ayojon:viewchange', ({detail}) => {
  shown = null;
  renderEventLinks();
  if (detail.view === 'planner') {
    $('#export-feedback').textContent = EXPORT_NOTE;
    loadScopes();
  }
});
