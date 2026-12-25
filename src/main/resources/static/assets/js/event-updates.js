/* F17 (Nora): the public list of changes on the event page, newest first. */
import { $, api, escapeHtml } from './shared.js';
import { shortDate } from './event-format.js';

/** isStillShown() is false once the user has opened another event or left the page. */
export async function loadUpdates(event, isStillShown) {
  const section = $('#event-updates');
  const list = $('#event-updates-list');
  section.hidden = true;
  list.innerHTML = '';

  try {
    const changes = await api(`/api/events/${event.id}/changes`);
    if (!isStillShown() || changes.length === 0) return;

    let rows = '';
    for (const change of changes) {
      rows += `
        <li>
          <strong>${escapeHtml(shortDate(change.changedAt))}</strong>
          <span>${escapeHtml(change.description)}</span>
        </li>`;
    }
    list.innerHTML = rows;
    section.hidden = false;
  } catch {
    // The page still works without the history, so the section stays hidden.
  }
}
