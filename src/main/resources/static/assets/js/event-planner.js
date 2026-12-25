/* F10 (Tasnia): the "Add to Planner" button on the event page. The Planner page is planner.js. */
import { $, api, escapeHtml, toast } from './shared.js';

/** isStillShown() is false once the user has opened another event or left the page. */
export async function setupPlanner(event, isStillShown) {
  const button = $('#event-planner-btn');
  const feedback = $('#event-planner-feedback');
  let inPlanner = false;

  feedback.textContent = '';
  button.onclick = null;
  button.disabled = true;
  button.textContent = 'Add to Planner';

  function showButton() {
    button.disabled = false;
    button.textContent = inPlanner ? '✓ In Planner' : 'Add to Planner';
    button.setAttribute('aria-pressed', String(inPlanner));
  }

  function showMessage(message) {
    feedback.innerHTML = escapeHtml(message);
    if (inPlanner) feedback.innerHTML += ' <a href="#planner">Open Planner ↗</a>';
  }

  /** Adds the event to the planner, or removes it if it is already there. */
  async function changePlanner() {
    button.disabled = true;
    button.textContent = inPlanner ? 'Removing…' : 'Adding…';
    feedback.textContent = '';
    try {
      const answer = await api(`/api/planner/events/${event.id}`, {
        method: inPlanner ? 'DELETE' : 'POST',
      });
      if (!isStillShown()) return;

      inPlanner = Boolean(answer?.inPlanner);
      showButton();
      const defaultMessage = inPlanner ? 'Added to your planner.' : 'Removed from your planner.';
      showMessage(answer?.message || defaultMessage);
      if (answer?.message) toast(answer.message);

      // Tells the Discover and Planner pages that the plan changed.
      document.dispatchEvent(
        new CustomEvent('ayojon:plannerchange', { detail: answer?.planner || null }),
      );
    } catch (error) {
      if (error.status === 401) {
        window.location.hash = '#login';
        return;
      }
      showButton();
      feedback.textContent = error.message || 'Could not update planner.';
    }
  }

  try {
    const status = await api(`/api/planner/events/${event.id}`);
    if (!isStillShown()) return;
    inPlanner = Boolean(status?.inPlanner);
  } catch (error) {
    if (!isStillShown()) return;
    if (error.status && error.status !== 401) feedback.textContent = error.message;
  }

  showButton();
  button.onclick = changePlanner;
}
