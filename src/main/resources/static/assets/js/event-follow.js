/* F12 (Nawshin): the "Follow Event Updates" button on the event page.
   The notifications themselves are shown by notifications.js. */
import { $, api } from './shared.js';

/** isStillShown() is false once the user has opened another event or left the page. */
export async function setupFollow(event, isStillShown) {
  const button = $('#event-follow-btn');
  const feedback = $('#event-follow-feedback');
  const countLabel = $('#event-follower-count');
  let following = false;

  feedback.textContent = '';
  countLabel.textContent = '';
  button.onclick = null;
  button.disabled = true;

  function showCount(count) {
    const people = count === 1 ? '1 follower' : `${count || 0} followers`;
    countLabel.textContent = `${people} receiving live updates`;
  }

  function showButton() {
    button.disabled = false;
    button.textContent = following ? '✓ Following Updates' : '🔔 Follow Event Updates';
    button.setAttribute('aria-pressed', String(following));
  }

  /** Follows the event, or stops following it if the user already does. */
  async function changeFollow() {
    button.disabled = true;
    feedback.textContent = '';
    try {
      const answer = await api(`/api/events/${event.id}/follow`, {
        method: following ? 'DELETE' : 'POST',
      });
      if (!isStillShown()) return;

      following = Boolean(answer?.following);
      showCount(answer?.followerCount);
      showButton();
      const defaultMessage = following ? 'Following this event.' : 'Unfollowed event.';
      feedback.textContent = answer?.message || defaultMessage;
      document.dispatchEvent(
        new CustomEvent('ayojon:followchange', { detail: { eventId: event.id, following } }),
      );
    } catch (error) {
      if (error.status === 401) {
        window.location.hash = '#login';
        return;
      }
      showButton();
      feedback.textContent = error.message || 'Could not update follow preference.';
    }
  }

  try {
    const status = await api(`/api/events/${event.id}/follow`);
    if (!isStillShown()) return;
    following = Boolean(status?.following);
    showCount(status?.followerCount);
  } catch (error) {
    if (!isStillShown()) return;
    if (error.status && error.status !== 401) feedback.textContent = error.message;
  }

  showButton();
  button.onclick = changeFollow;
}
