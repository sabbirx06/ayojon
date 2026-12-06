import { $, escapeHtml, api, toast } from './shared.js';

/* --- VIEW: dispute reports (Nora, Sprint 3, F3) ---
 * The "Report listing / flag spam" button on the event page opens #dispute-modal. The form sends
 * POST /api/disputes (DisputeController); admins then handle it in the Admin panel's Dispute Reports tab.
 */
export const MIN_DETAILS = 10;
export const MAX_DETAILS = 1000;

const STATUS_TEXT = {
  PENDING: 'Waiting for review',
  UNDER_REVIEW: 'Being reviewed',
  RESOLVED: 'Resolved',
  DISMISSED: 'Closed without action'
};
const isOpen = status => status === 'PENDING' || status === 'UNDER_REVIEW';

/** The problem with the form values, or null if they can be sent. Mirrors DisputeController's checks. */
export function validateReport({reason, details}) {
  if (!reason) return 'Choose a reason for your report.';
  const text = (details || '').trim();
  if (text.length < MIN_DETAILS || text.length > MAX_DETAILS) {
    return `Please describe the problem in ${MIN_DETAILS}–${MAX_DETAILS} characters.`;
  }
  return null;
}

// Dispute times come from the database as "2026-12-06 09:48:12.5" with no zone (UTC, like check-ins).
function reportDate(raw) {
  const date = new Date(`${String(raw || '').replace(' ', 'T')}Z`);
  return Number.isNaN(date.getTime()) ? '' : date.toLocaleDateString('en-GB', {timeZone: 'Asia/Dhaka', day: 'numeric', month: 'short', year: 'numeric'});
}

const form = $('#dispute-form');
let target = null;      // the event open on the detail page: {id, title}
let sending = false;

function setFeedback(message) {
  $('#dispute-feedback').textContent = message || '';
}

function updateCount() {
  $('#dispute-count').textContent = form.elements.details.value.length;
}

function lock(locked, message) {
  $('#dispute-fieldset').disabled = locked;
  if (message) setFeedback(message);
}

function renderHistory(reports) {
  const box = $('#dispute-history');
  box.hidden = !reports.length;
  $('#dispute-history-list').innerHTML = reports.map(report => `
    <li>
      <strong>${escapeHtml(report.reason)}</strong>
      <span class="muted small">${escapeHtml(STATUS_TEXT[report.status] || report.status)} · ${escapeHtml(reportDate(report.createdAt))}</span>
    </li>`).join('');
}

// Opens fresh: empty form, and the user's earlier reports for this event. An open report blocks a second one.
async function prepare() {
  const event = target;
  form.reset();
  updateCount();
  setFeedback('');
  renderHistory([]);
  $('#dispute-event-name').textContent = event ? event.title : 'this listing';
  if (!event) {
    lock(true, 'Open an event page to report a listing.');
    return;
  }
  lock(false);
  try {
    const mine = (await api('/api/disputes/mine')).filter(report => report.eventId === event.id);
    if (target !== event) return;
    renderHistory(mine);
    if (mine.some(report => isOpen(report.status))) {
      lock(true, 'You already have an open report for this event. An admin will review it soon.');
    }
  } catch {
    // The form still works without the history; the server also blocks duplicates.
  }
}

async function submit(submitEvent) {
  submitEvent.preventDefault();
  const event = target;
  if (sending || !event) return;
  const values = {reason: form.elements.reason.value, details: form.elements.details.value};
  const problem = validateReport(values);
  if (problem) {
    setFeedback(problem);
    return;
  }
  sending = true;
  $('#dispute-submit').disabled = true;
  setFeedback('Sending your report…');
  try {
    const result = await api('/api/disputes', {
      method: 'POST',
      headers: {'Content-Type': 'application/json'},
      body: JSON.stringify({eventId: event.id, reason: values.reason, details: values.details.trim()})
    });
    form.reset();
    updateCount();
    setFeedback('');
    $('#dispute-modal').close();
    toast(result?.message || 'Your report was sent to the admins.');
  } catch (error) {
    if (error.status === 401) {
      $('#dispute-modal').close();
      location.hash = '#login';
    } else {
      setFeedback(error.message);
      if (error.status === 409) prepare(); // already reported: show it and lock the form
    }
  } finally {
    sending = false;
    $('#dispute-submit').disabled = false;
  }
}

form.addEventListener('submit', submit);
form.elements.details.addEventListener('input', updateCount);

// app.js opens the dialog on this click; this fills it in.
document.addEventListener('click', event => {
  if (event.target.closest('[data-dialog="dispute-modal"]')) prepare();
});

document.addEventListener('ayojon:eventshown', ({detail}) => {
  target = {id: detail.event.id, title: detail.event.title};
});
document.addEventListener('ayojon:viewchange', () => {
  target = null; // event-detail.js announces the event again once it has loaded
});
