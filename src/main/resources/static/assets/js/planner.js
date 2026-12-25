/* The Planner page.
     F10 (Tasnia): the planned events, grouped by day
     F11 (Nawshin): the warning when two of them overlap */
import { $, escapeHtml, api, toast } from './shared.js';
import { timeRange, dayHeading } from './event-format.js';

let loadNumber = 0; // the newest load; older answers are ignored

// ==================== Loading ====================

export async function loadPlanner() {
  loadNumber++;
  const thisLoad = loadNumber;
  $('#planner-status').textContent = 'Loading planner…';

  try {
    const planner = await api('/api/planner');
    if (thisLoad !== loadNumber) return;
    showPlanner(planner);
  } catch (error) {
    if (thisLoad !== loadNumber) return;
    if (error.status === 401) {
      location.hash = '#login';
      return;
    }
    showOverlapWarning([]);
    $('#planner-status').textContent = '';
    $('#itinerary-timeline').innerHTML = `
      <div class="card empty-state planner-empty">
        <h2>Planner could not be loaded</h2>
        <p>${escapeHtml(error.message || 'Please try again.')}</p>
      </div>`;
  }
}

/** The server sends { events, overlaps, conflictingEventIds }. The events are sorted by time. */
function showPlanner(planner) {
  showOverlapWarning(planner.overlaps);
  showStatus(planner);

  if (planner.events.length === 0) {
    $('#itinerary-timeline').innerHTML = `
      <div class="card empty-state planner-empty">
        <h2>Your planner is empty</h2>
        <p>Browse upcoming events and press <strong>Add to Planner</strong> to organize your schedule and check for overlapping times.</p>
        <a class="btn btn-outline" href="#discover">Discover events ↗</a>
      </div>`;
    return;
  }

  let html = '';
  for (const day of groupByDay(planner.events)) {
    html += daySection(day, planner.overlaps);
  }
  $('#itinerary-timeline').innerHTML = html;
}

function showStatus({ events, overlaps }) {
  if (events.length === 0) {
    $('#planner-status').textContent = '';
    return;
  }
  const eventText = countText(events.length, 'scheduled event');
  const overlapText =
    overlaps.length === 0
      ? 'No overlapping timestamps'
      : `${countText(overlaps.length, 'timestamp overlap')} detected`;
  $('#planner-status').textContent = `${eventText} · ${overlapText}`;
}

function countText(count, word) {
  return count === 1 ? `1 ${word}` : `${count} ${word}s`;
}

// ==================== F10 the days and their events ====================

/** Returns one { heading, events } for each day, in the same order as the events. */
function groupByDay(events) {
  const days = new Map();
  for (const event of events) {
    const heading = dayHeading(event.startTime);
    if (!days.has(heading.dateKey)) {
      days.set(heading.dateKey, { heading, events: [] });
    }
    days.get(heading.dateKey).events.push(event);
  }
  return [...days.values()];
}

function daySection({ heading, events }, overlaps) {
  const label = `${heading.weekday} ${heading.dateText}`;
  return `
    <section class="day-column" aria-label="${escapeHtml(label)}">
      <header>
        <span class="eyebrow">${escapeHtml(heading.dateText)}</span>
        <h2>${escapeHtml(heading.weekday)}</h2>
        <span class="muted small">GMT+6</span>
      </header>
      <div class="timeline-slots">
        ${events.map((event) => eventSlot(event, overlaps)).join('')}
      </div>
    </section>`;
}

function eventSlot(event, overlaps) {
  const overlappingTitles = titlesOverlappingWith(event.eventId, overlaps);
  let slotClass = 'timeline-slot planner-slot';
  let warning = '';
  if (overlappingTitles.length > 0) {
    slotClass += ' timeline-slot-conflict';
    warning = `<p class="conflict-pill">⚠ Overlaps with ${escapeHtml(overlappingTitles.join(', '))}</p>`;
  }

  const verified = event.verified
    ? '<span class="trust-badge">✧ Verified</span>'
    : '<span class="badge badge-unverified">Not verified</span>';

  let status = '';
  if (event.status !== 'PUBLISHED') {
    status = `<span class="badge badge-status">${escapeHtml(event.status)}</span>`;
  }

  return `
    <article class="${slotClass}" data-event-id="${event.eventId}">
      <time>${escapeHtml(timeRange(event.startTime, event.endTime))}</time>
      <div class="planner-slot-body">
        <div class="planner-slot-header">
          <h3><a href="#event-detail?id=${event.eventId}">${escapeHtml(event.title)}</a></h3>
          ${verified}
          ${status}
        </div>
        <p class="planner-slot-meta">${escapeHtml(event.category)} · ⌖ ${escapeHtml(event.venueName)}, ${escapeHtml(event.area)}</p>
        ${warning}
        <div class="planner-slot-actions">
          <button type="button" class="btn btn-outline planner-remove-btn" data-event-id="${event.eventId}">Remove</button>
        </div>
      </div>
    </article>`;
}

// ==================== F11 overlaps ====================

/** The titles of all events that overlap with this one. */
function titlesOverlappingWith(eventId, overlaps) {
  const titles = [];
  for (const overlap of overlaps) {
    if (overlap.firstEventId === eventId) titles.push(overlap.secondEventTitle);
    if (overlap.secondEventId === eventId) titles.push(overlap.firstEventTitle);
  }
  return titles;
}

/** The box above the planner that lists every overlap. */
function showOverlapWarning(overlaps) {
  $('#conflict-alert-banner').hidden = overlaps.length === 0;
  $('#conflict-alert-title').textContent =
    `⚠ Time Collision Detected (${countText(overlaps.length, 'overlap')})`;

  let rows = '';
  for (const overlap of overlaps) {
    const firstTime = timeRange(overlap.firstStartTime, overlap.firstEndTime);
    const secondTime = timeRange(overlap.secondStartTime, overlap.secondEndTime);
    const sharedTime = timeRange(overlap.overlapStart, overlap.overlapEnd);
    const day = dayHeading(overlap.overlapStart).dateText;
    rows += `
      <li>
        <strong>${escapeHtml(overlap.firstEventTitle)}</strong> (${escapeHtml(firstTime)}) overlaps with
        <strong>${escapeHtml(overlap.secondEventTitle)}</strong> (${escapeHtml(secondTime)})
        on ${escapeHtml(day)} (${escapeHtml(sharedTime)}).
      </li>`;
  }
  $('#conflict-alert-list').innerHTML = `<ul class="conflict-list">${rows}</ul>`;
}

// ==================== Remove an event ====================

async function removeEvent(button) {
  const eventId = Number(button.dataset.eventId);
  button.disabled = true;
  button.textContent = 'Removing…';

  try {
    const answer = await api(`/api/planner/events/${eventId}`, { method: 'DELETE' });
    showPlanner(answer.planner);
    document.dispatchEvent(new CustomEvent('ayojon:plannerchange', { detail: answer.planner }));
    toast(answer.message);
  } catch (error) {
    if (error.status === 401) {
      location.hash = '#login';
      return;
    }
    button.disabled = false;
    button.textContent = 'Remove';
    toast(error.message || 'Could not remove event from planner.');
  }
}

// ==================== Start ====================

function reloadIfOpen() {
  const isOpen = !$('#planner-view').hidden;
  if (isOpen) loadPlanner();
}

export function initPlannerView() {
  $('#itinerary-timeline').addEventListener('click', (event) => {
    const button = event.target.closest('.planner-remove-btn');
    if (button) removeEvent(button);
  });

  document.addEventListener('ayojon:viewchange', ({ detail }) => {
    if (detail.view === 'planner') loadPlanner();
  });
  document.addEventListener('ayojon:sessionchange', reloadIfOpen); // logged in or out
  document.addEventListener('ayojon:notification', reloadIfOpen); // an event changed (F12)
}
