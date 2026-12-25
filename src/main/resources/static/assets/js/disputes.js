/* F14 (Nora): the "Report listing" form on the event page.
   Admins see the reports in the Admin Panel (admin.js). */
import { $, escapeHtml, api, toast } from './shared.js';

const MIN_DETAILS = 10;
const MAX_DETAILS = 1000;

const STATUS_TEXT = {
  PENDING: 'Waiting for review',
  UNDER_REVIEW: 'Being reviewed',
  RESOLVED: 'Resolved',
  DISMISSED: 'Closed without action',
};

const form = $('#dispute-form');
let reportedEvent = null; // the event that is open on the event page

// ==================== Open the form ====================

/** Empties the form and shows the user's earlier reports about this event. */
async function prepareForm() {
  const event = reportedEvent;
  form.reset();
  showCharacterCount();
  showMessage('');
  showEarlierReports([]);

  if (!event) {
    $('#dispute-event-name').textContent = 'this listing';
    lockForm('Open an event page to report a listing.');
    return;
  }
  $('#dispute-event-name').textContent = event.title;
  $('#dispute-fieldset').disabled = false;

  try {
    const allReports = await api('/api/disputes/mine');
    if (event !== reportedEvent) return; // the user opened another event

    const reports = allReports.filter((report) => report.eventId === event.id);
    showEarlierReports(reports);
    if (reports.some(isOpen)) {
      lockForm('You already have an open report for this event. An admin will review it soon.');
    }
  } catch {
    // The form works without the earlier reports. The server also refuses a second open report.
  }
}

function isOpen(report) {
  return report.status === 'PENDING' || report.status === 'UNDER_REVIEW';
}

function lockForm(message) {
  $('#dispute-fieldset').disabled = true;
  showMessage(message);
}

function showEarlierReports(reports) {
  let html = '';
  for (const report of reports) {
    const status = STATUS_TEXT[report.status] || report.status;
    html += `
      <li>
        <strong>${escapeHtml(report.reason)}</strong>
        <span class="muted small">${escapeHtml(status)} · ${escapeHtml(reportDate(report.createdAt))}</span>
      </li>`;
  }
  $('#dispute-history-list').innerHTML = html;
  $('#dispute-history').hidden = reports.length === 0;
}

/** The database sends "2026-12-06 09:48:12.5" in UTC. "Z" at the end means UTC. */
function reportDate(value) {
  if (!value) return '';
  const date = new Date(`${value.replace(' ', 'T')}Z`);
  return date.toLocaleDateString('en-GB', {
    timeZone: 'Asia/Dhaka',
    day: 'numeric',
    month: 'short',
    year: 'numeric',
  });
}

// ==================== Send the form ====================

/** Returns the problem as text, or null if the form is fine. The server checks the same rules. */
export function validateReport({ reason, details }) {
  if (!reason) return 'Choose a reason for your report.';

  const length = details.trim().length;
  if (length < MIN_DETAILS || length > MAX_DETAILS) {
    return `Please describe the problem in ${MIN_DETAILS}-${MAX_DETAILS} characters.`;
  }
  return null;
}

async function sendReport(submitEvent) {
  submitEvent.preventDefault(); // stop the browser from reloading the page
  if (!reportedEvent) return;

  const reason = form.elements.reason.value;
  const details = form.elements.details.value;
  const problem = validateReport({ reason, details });
  if (problem) {
    showMessage(problem);
    return;
  }

  const button = $('#dispute-submit');
  button.disabled = true;
  showMessage('Sending your report…');
  try {
    const answer = await api('/api/disputes', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ eventId: reportedEvent.id, reason, details: details.trim() }),
    });
    form.reset();
    showMessage('');
    $('#dispute-modal').close();
    toast(answer.message);
  } catch (error) {
    showError(error);
  } finally {
    button.disabled = false;
  }
}

function showError(error) {
  if (error.status === 401) {
    $('#dispute-modal').close();
    location.hash = '#login';
    return;
  }
  showMessage(error.message);
  if (error.status === 409) prepareForm(); // already reported: show that report
}

// ==================== Small helpers ====================

function showMessage(text) {
  $('#dispute-feedback').textContent = text;
}

function showCharacterCount() {
  $('#dispute-count').textContent = form.elements.details.value.length;
}

// ==================== Buttons ====================

form.addEventListener('submit', sendReport);
form.elements.details.addEventListener('input', showCharacterCount);

// app.js opens the window on the same click.
document.addEventListener('click', (event) => {
  if (event.target.closest('[data-dialog="dispute-modal"]')) prepareForm();
});

/** event-detail.js sends this event after it has loaded an event. */
document.addEventListener('ayojon:eventshown', ({ detail }) => {
  reportedEvent = detail.event;
});
document.addEventListener('ayojon:viewchange', () => {
  reportedEvent = null;
});
