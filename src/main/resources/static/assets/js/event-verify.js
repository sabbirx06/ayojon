/* F7 (Nawshin): the "Verified" badge on the event page, and the buttons an admin uses to change it. */
import { $, api, toast } from './shared.js';

export function showVerifiedBadge(event) {
  const badge = $('#event-verified');
  if (event.verified) {
    badge.textContent = '✧ Verified';
    badge.className = 'badge badge-verified';
    badge.title = 'Authenticated Verified trust badge issued by an Ayojon Admin';
  } else {
    badge.textContent = 'Not verified';
    badge.className = 'badge badge-unverified';
    badge.title = 'This event has not been verified by an admin';
  }
}

/** Only decides what to show. The server checks the admin role again on every request. */
export function isAdmin() {
  const { userRole, previewRole } = document.documentElement.dataset;
  return userRole === 'ADMIN' && (!previewRole || previewRole === 'ADMIN');
}

/** isStillShown() is false once the user has opened another event or left the page. */
export function setupAdminVerify(event, isStillShown) {
  const box = $('#event-admin-verify-box');
  const question = $('#event-verify-prompt');
  const feedback = $('#event-verify-feedback');
  const openButton = $('#event-verify-btn');
  const yesButton = $('#event-verify-yes');
  const noButton = $('#event-verify-no');

  function setButtonsDisabled(disabled) {
    openButton.disabled = disabled;
    yesButton.disabled = disabled;
    noButton.disabled = disabled;
  }

  async function saveVerified(verified) {
    setButtonsDisabled(true);
    feedback.textContent = 'Saving verification status…';
    try {
      const answer = await api(`/api/admin/events/${event.id}/verify`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ verified }),
      });
      if (!isStillShown()) return;

      event.verified = Boolean(answer?.verified);
      showVerifiedBadge(event);
      question.hidden = true;
      const defaultMessage = event.verified
        ? 'Event marked as Verified.'
        : 'Event marked as Not verified.';
      feedback.textContent = answer?.message || defaultMessage;
      toast(feedback.textContent);
    } catch (error) {
      if (!isStillShown()) return;
      feedback.textContent = error.message || 'Could not update verification status.';
    } finally {
      setButtonsDisabled(false);
    }
  }

  question.hidden = true;
  feedback.textContent = '';

  if (!isAdmin()) {
    box.hidden = true;
    openButton.onclick = null;
    yesButton.onclick = null;
    noButton.onclick = null;
    return;
  }

  box.hidden = false;
  setButtonsDisabled(false);
  openButton.onclick = () => {
    question.hidden = !question.hidden;
    feedback.textContent = '';
  };
  yesButton.onclick = () => saveVerified(true);
  noButton.onclick = () => saveVerified(false);
}
