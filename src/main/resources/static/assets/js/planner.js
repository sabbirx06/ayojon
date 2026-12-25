import { $, escapeHtml, api, toast } from './shared.js';
import { timeRange, dayHeading } from './event-format.js';

let initialized = false;
let latestLoad = 0;

function overlapPartnersByEvent(overlaps) {
  const map = new Map();
  for (const overlap of overlaps || []) {
    if (!map.has(overlap.firstEventId)) map.set(overlap.firstEventId, []);
    if (!map.has(overlap.secondEventId)) map.set(overlap.secondEventId, []);
    map.get(overlap.firstEventId).push(overlap.secondEventTitle);
    map.get(overlap.secondEventId).push(overlap.firstEventTitle);
  }
  return map;
}

function renderConflicts(overlaps) {
  const banner = $('#conflict-alert-banner');
  const titleEl = $('#conflict-alert-title');
  const listEl = $('#conflict-alert-list');
  if (!banner) return;

  const items = Array.isArray(overlaps) ? overlaps : [];
  if (!items.length) {
    banner.hidden = true;
    if (listEl) listEl.innerHTML = '';
    return;
  }

  banner.hidden = false;
  if (titleEl) {
    titleEl.textContent = items.length === 1
      ? '⚠ Time Collision Detected (1 overlap)'
      : `⚠ Time Collision Detected (${items.length} overlaps)`;
  }
  if (listEl) {
    listEl.innerHTML = `<ul class="conflict-list">${items.map(o => {
      const firstRange = timeRange(o.firstStartTime, o.firstEndTime);
      const secondRange = timeRange(o.secondStartTime, o.secondEndTime);
      const overlapWindow = timeRange(o.overlapStart, o.overlapEnd);
      const day = dayHeading(o.overlapStart).dateText;
      return `<li><strong>${escapeHtml(o.firstEventTitle)}</strong> (${escapeHtml(firstRange)}) overlaps with <strong>${escapeHtml(o.secondEventTitle)}</strong> (${escapeHtml(secondRange)}) on ${escapeHtml(day)} (${escapeHtml(overlapWindow)}).</li>`;
    }).join('')}</ul>`;
  }
}

function renderTimeline(summary) {
  const timeline = $('#itinerary-timeline');
  const status = $('#planner-status');
  if (!timeline) return;

  const events = Array.isArray(summary?.events) ? summary.events : [];
  const overlaps = Array.isArray(summary?.overlaps) ? summary.overlaps : [];
  const conflictingIds = new Set(summary?.conflictingEventIds || []);
  const partners = overlapPartnersByEvent(overlaps);

  renderConflicts(overlaps);

  if (status) {
    if (!events.length) {
      status.textContent = '';
    } else {
      const conflictNote = overlaps.length
        ? ` · ${overlaps.length} timestamp overlap${overlaps.length === 1 ? '' : 's'} detected`
        : ' · No overlapping timestamps';
      status.textContent = `${events.length} scheduled event${events.length === 1 ? '' : 's'}${conflictNote}`;
    }
  }

  if (!events.length) {
    timeline.innerHTML = `
      <div class="card empty-state planner-empty">
        <h2>Your planner is empty</h2>
        <p>Browse upcoming events and press <strong>Add to Planner</strong> to organize your schedule and check for overlapping times.</p>
        <a class="btn btn-outline" href="#discover">Discover events ↗</a>
      </div>`;
    return;
  }

  const groups = new Map();
  for (const ev of events) {
    const heading = dayHeading(ev.startTime);
    if (!groups.has(heading.dateKey)) {
      groups.set(heading.dateKey, { heading, events: [] });
    }
    groups.get(heading.dateKey).events.push(ev);
  }

  timeline.innerHTML = [...groups.values()].map(({ heading, events: dayEvents }) => `
    <section class="day-column" aria-label="${escapeHtml(heading.weekday)} ${escapeHtml(heading.dateText)}">
      <header>
        <span class="eyebrow">${escapeHtml(heading.dateText)}</span>
        <h2>${escapeHtml(heading.weekday)}</h2>
        <span class="muted small">GMT+6</span>
      </header>
      <div class="timeline-slots">
        ${dayEvents.map(ev => {
          const isConflict = conflictingIds.has(ev.eventId);
          const overlapNames = [...new Set(partners.get(ev.eventId) || [])];
          const statusNote = ev.status && ev.status !== 'PUBLISHED'
            ? `<span class="badge badge-status">${escapeHtml(ev.status)}</span>`
            : '';
          return `
            <article class="timeline-slot planner-slot${isConflict ? ' timeline-slot-conflict' : ''}" data-event-id="${ev.eventId}">
              <time>${escapeHtml(timeRange(ev.startTime, ev.endTime))}</time>
              <div class="planner-slot-body">
                <div class="planner-slot-header">
                  <h3><a href="#event-detail?id=${ev.eventId}">${escapeHtml(ev.title)}</a></h3>
                  ${ev.verified ? '<span class="trust-badge">✧ Verified</span>' : '<span class="badge badge-unverified">Not verified</span>'}
                  ${statusNote}
                </div>
                <p class="planner-slot-meta">${escapeHtml(ev.category)} · ⌖ ${escapeHtml(ev.venueName)}, ${escapeHtml(ev.area)}</p>
                ${isConflict ? `<p class="conflict-pill">⚠ Overlaps with ${escapeHtml(overlapNames.join(', '))}</p>` : ''}
                <div class="planner-slot-actions">
                  <button type="button" class="btn btn-outline planner-remove-btn" data-event-id="${ev.eventId}">Remove</button>
                </div>
              </div>
            </article>`;
        }).join('')}
      </div>
    </section>`).join('');
}

export async function loadPlanner() {
  const timeline = $('#itinerary-timeline');
  const status = $('#planner-status');
  if (!timeline) return;

  const req = ++latestLoad;
  if (status) status.textContent = 'Loading planner…';
  try {
    const summary = await api('/api/planner');
    if (req !== latestLoad) return;
    renderTimeline(summary);
  } catch (err) {
    if (req !== latestLoad) return;
    if (err?.status === 401) {
      window.location.hash = '#login';
      return;
    }
    renderConflicts([]);
    if (status) status.textContent = '';
    timeline.innerHTML = `
      <div class="card empty-state planner-empty">
        <h2>Planner could not be loaded</h2>
        <p>${escapeHtml(err?.message || 'Please try again.')}</p>
      </div>`;
  }
}

export function initPlannerView() {
  if (initialized) return;
  initialized = true;

  const timeline = $('#itinerary-timeline');
  if (timeline) {
    timeline.addEventListener('click', async event => {
      const btn = event.target.closest('.planner-remove-btn');
      if (!btn) return;
      const eventId = Number(btn.dataset.eventId);
      if (!eventId) return;

      btn.disabled = true;
      btn.textContent = 'Removing…';
      try {
        const res = await api(`/api/planner/events/${eventId}`, { method: 'DELETE' });
        if (res?.planner) {
          renderTimeline(res.planner);
          document.dispatchEvent(new CustomEvent('ayojon:plannerchange', { detail: res.planner }));
        } else {
          await loadPlanner();
        }
        toast(res?.message || 'Removed from your planner.');
      } catch (err) {
        if (err?.status === 401) {
          window.location.hash = '#login';
          return;
        }
        btn.disabled = false;
        btn.textContent = 'Remove';
        toast(err?.message || 'Could not remove event from planner.');
      }
    });
  }

  document.addEventListener('ayojon:viewchange', ({ detail }) => {
    if (detail.view === 'planner') {
      loadPlanner();
    }
  });

  document.addEventListener('ayojon:sessionchange', () => {
    const view = $('#planner-view');
    if (view && !view.hidden) {
      loadPlanner();
    }
  });

  document.addEventListener('ayojon:notification', () => {
    const view = $('#planner-view');
    if (view && !view.hidden) {
      loadPlanner();
    }
  });
}
