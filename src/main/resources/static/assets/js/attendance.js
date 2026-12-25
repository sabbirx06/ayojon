/* F3 and F20 (Sabbir): the check-in history on the Profile page.
   The "Check In" button itself is on the event page, in event-check-in.js. */
import { api, escapeHtml } from './shared.js';

const dhakaTime = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Dhaka',
  dateStyle: 'medium',
  timeStyle: 'medium',
});

/** The database saves check-in times in UTC. The "Z" tells JavaScript that, then we show Dhaka time. */
function checkInTime(value) {
  if (!value) return 'Time unavailable';
  return `${dhakaTime.format(new Date(`${value}Z`))} BDT`;
}

export function createAttendance(root, { request = api, getUser }) {
  // Goes up by one each time the panel is cleared, so late answers can be ignored.
  let visitNumber = 0;

  function clear() {
    visitNumber++;
    root.replaceChildren();
  }

  async function activate() {
    clear();
    if (!getUser()) return;

    const myVisit = visitNumber;
    const isStillOpen = () => myVisit === visitNumber && getUser();

    root.innerHTML = `
      <section class="card content-section" aria-label="Attendance history">
        <h2>Your attendance history</h2>
        <div data-history aria-live="polite">Loading history…</div>
      </section>`;
    const historyBox = root.querySelector('[data-history]');

    // The history only has event numbers, so the event list is needed for the titles.
    let events = [];
    try {
      events = await request('/api/attendance/events');
    } catch {
      // The history can still be shown with event numbers.
    }
    if (!isStillOpen()) return;

    try {
      const history = await request('/api/attendance/me');
      if (!isStillOpen()) return;
      historyBox.innerHTML = historyHtml(history, events);
    } catch (error) {
      if (!isStillOpen()) return;
      historyBox.textContent = error.message;
    }
  }

  return { activate, clear };
}

function historyHtml(history, events) {
  if (history.length === 0) return '<p>No check-ins yet.</p>';

  let html = '';
  for (const checkIn of history) {
    const event = events.find((item) => item.id === checkIn.eventId);
    const title = event ? event.title : `Event #${checkIn.eventId}`;
    html += `<p>${escapeHtml(title)} · ${checkInTime(checkIn.checkedInAt)}</p>`;
  }
  return html;
}
