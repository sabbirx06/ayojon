/* F3 (Sabbir): the "Check In" button and the attendee count on the event page. */
import { $, api } from './shared.js';
import { countText } from './attendance-places.js';

/** isStillShown() is false once the user has opened another event or left the page. */
export async function setupCheckIn(event, isStillShown) {
  const button = $('#event-check-in');
  const feedback = $('#event-check-in-feedback');
  feedback.textContent = '';
  button.onclick = null;

  showAttendeeCount(event.id);

  if (event.cancelled) {
    button.disabled = true;
    button.textContent = 'Event cancelled';
    return;
  }

  let alreadyCheckedIn = false;
  try {
    const status = await api(`/api/attendance/events/${event.id}/status`);
    alreadyCheckedIn = Boolean(status?.checkedIn);
  } catch {
    // The status could not be loaded. The server still refuses a second check-in.
  }
  if (!isStillShown()) return;

  if (alreadyCheckedIn) {
    showCheckedIn(button, feedback, 'You have checked in to this event.');
    return;
  }

  button.disabled = false;
  button.textContent = '✔ Check In to Event';
  button.onclick = () => checkIn(event, button, feedback);
}

async function checkIn(event, button, feedback) {
  button.disabled = true;
  button.textContent = 'Checking in…';
  feedback.textContent = '';

  try {
    await api('/api/attendance/check-in', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ eventId: event.id }),
    });
    showCheckedIn(button, feedback, 'Check-in recorded!');
    showAttendeeCount(event.id);

    // Tells the rest of the page to refresh, for example so the review form opens.
    document.dispatchEvent(new CustomEvent('ayojon:sessionchange'));
  } catch (error) {
    if (error.status === 401) {
      window.location.hash = '#login';
    } else if (error.status === 409) {
      // 409 Conflict: the server already has this check-in.
      showCheckedIn(button, feedback, 'You have already checked in.');
    } else {
      button.disabled = false;
      button.textContent = '✔ Check In to Event';
      feedback.textContent = error.message;
    }
  }
}

function showCheckedIn(button, feedback, message) {
  button.disabled = true;
  button.textContent = '✔ Checked In';
  feedback.textContent = message;
}

async function showAttendeeCount(eventId) {
  const label = $('#event-attendance-count');
  try {
    const answer = await api(`/api/attendance/events/${eventId}/count`);
    label.textContent = `${countText(answer?.attendanceCount || 0, 'attendee')} checked in`;
  } catch {
    label.textContent = '';
  }
}
