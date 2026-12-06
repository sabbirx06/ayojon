import { $, $$, escapeHtml, api, toast } from './shared.js';
import { shortDate, priceText, safeUrl } from './event-format.js';

/* --- VIEW: Discover search and filters (Tasnia, Sprint 1, F5) --- */
// Tasnia: Sprint 2 trending feed. Nora: Sprint 2 GPS radius. Sabbir: Sprint 3 recommendations.
const form = $('#discover-filters');
let categoriesLoaded = false;
let latestSearch = 0;
let typingTimer;
let plannedIds = new Set();
let conflictingIds = new Set();

function selectedCategory() {
  return $('.category-pills button.active')?.dataset.category || '';
}

function selectCategory(button) {
  $$('.category-pills button').forEach(item => {
    item.classList.toggle('active', item === button);
    item.setAttribute('aria-pressed', String(item === button));
  });
}

/** Turns the form into ?q=...&city=... and leaves out empty filters. */
function searchParams() {
  const values = {
    q: form.elements.query.value.trim(),
    categoryId: selectedCategory(),
    city: form.elements.city.value,
    from: form.elements.from.value,
    until: form.elements.until.value,
    price: form.elements.price.value
  };
  return new URLSearchParams(Object.entries(values).filter(([, value]) => value));
}

function showFeedback(title, message) {
  $('#search-results-grid').innerHTML = '';
  $('#search-feedback').innerHTML = `<h2>${escapeHtml(title)}</h2>${message ? `<p>${escapeHtml(message)}</p>` : ''}`;
  $('#search-feedback').hidden = false;
}

function applyPlannerSummary(summary) {
  plannedIds = new Set((summary?.events || []).map(ev => ev.eventId));
  conflictingIds = new Set(summary?.conflictingEventIds || []);
}

function plannerButtonLabel(eventId) {
  if (!plannedIds.has(eventId)) return 'Add to Planner';
  return conflictingIds.has(eventId) ? '⚠ In Planner · Overlap' : '✓ In Planner';
}

function syncPlannerButtons() {
  $$('#search-results-grid .planner-card-btn').forEach(btn => {
    const id = Number(btn.dataset.eventId);
    const inPlanner = plannedIds.has(id);
    const hasOverlap = conflictingIds.has(id);
    btn.disabled = false;
    btn.dataset.inPlanner = String(inPlanner);
    btn.setAttribute('aria-pressed', String(inPlanner));
    btn.classList.toggle('has-overlap', inPlanner && hasOverlap);
    btn.textContent = plannerButtonLabel(id);
  });
}

function card(event) {
  const poster = safeUrl(event.posterUrl);
  const inPlanner = plannedIds.has(event.id);
  const hasOverlap = inPlanner && conflictingIds.has(event.id);
  return `
    <article class="event-card">
      <div class="event-image">
        ${poster ? `<img src="${escapeHtml(poster)}" alt="" width="700" height="438" loading="lazy">` : ''}
        <span class="date-chip">${escapeHtml(shortDate(event.startTime))}</span>
      </div>
      <div class="event-card-body">
        <span class="event-category">${escapeHtml(event.category)}</span>
        <h3><a class="card-link" href="#event-detail?id=${event.id}">${escapeHtml(event.title)}</a></h3>
        <p class="event-location">⌖ ${escapeHtml(event.venueName)}, ${escapeHtml(event.area)}</p>
        <div class="event-card-meta">
          <span class="event-price"><strong>${escapeHtml(priceText(event.price))}</strong></span>
          ${event.verified ? '<span class="trust-badge">✧ Verified</span>' : '<span class="badge badge-unverified">Not verified</span>'}
        </div>
        <div class="card-actions card-actions-single">
          <button type="button" class="planner-card-btn${hasOverlap ? ' has-overlap' : ''}" data-event-id="${event.id}" data-in-planner="${inPlanner}" aria-pressed="${inPlanner}">${plannerButtonLabel(event.id)}</button>
        </div>
      </div>
    </article>`;
}

async function search() {
  const request = ++latestSearch;
  $('#search-count').textContent = 'Searching…';
  showFeedback('Finding events…');
  try {
    const [events, planner] = await Promise.all([
      api(`/api/events?${searchParams()}`),
      api('/api/planner').catch(() => null)
    ]);
    if (request !== latestSearch) return; // a newer search has started
    if (planner) applyPlannerSummary(planner);
    $('#search-count').textContent = `${events.length} event${events.length === 1 ? '' : 's'} found`;
    if (!events.length) {
      showFeedback('No events match these filters.', 'Try another keyword, a different city or wider dates, or clear the filters.');
      return;
    }
    $('#search-feedback').hidden = true;
    $('#search-results-grid').innerHTML = events.map(card).join('');
  } catch (error) {
    if (request !== latestSearch) return;
    $('#search-count').textContent = '';
    showFeedback('Events could not be loaded.', error.message);
  }
}

async function loadCategories() {
  try {
    const categories = await api('/api/events/categories');
    $('.category-pills').insertAdjacentHTML('beforeend', categories.map(category =>
      `<button type="button" data-category="${category.id}" aria-pressed="false">${escapeHtml(category.name)}</button>`).join(''));
    categoriesLoaded = true;
  } catch {
    // Search still works without the category buttons; they are retried the next time Discover opens.
  }
}

// Some organizer poster links are dead; show the plain card background instead of a broken image.
$('#search-results-grid').addEventListener('error', event => {
  if (event.target.tagName === 'IMG') event.target.remove();
}, true);
$('#search-results-grid').addEventListener('click', async event => {
  const btn = event.target.closest('.planner-card-btn');
  if (!btn) return;
  event.preventDefault();
  event.stopPropagation();
  const eventId = Number(btn.dataset.eventId);
  if (!eventId) return;

  const currentlyInPlanner = btn.dataset.inPlanner === 'true';
  btn.disabled = true;
  btn.textContent = currentlyInPlanner ? 'Removing…' : 'Adding…';
  try {
    const res = await api(`/api/planner/events/${eventId}`, {
      method: currentlyInPlanner ? 'DELETE' : 'POST'
    });
    if (res?.planner) {
      applyPlannerSummary(res.planner);
    } else if (currentlyInPlanner) {
      plannedIds.delete(eventId);
    } else {
      plannedIds.add(eventId);
    }
    syncPlannerButtons();
    document.dispatchEvent(new CustomEvent('ayojon:plannerchange', { detail: res?.planner || null }));
    if (res?.message && $('#toast')) toast(res.message);
  } catch (err) {
    if (err?.status === 401) {
      window.location.hash = '#login';
      return;
    }
    syncPlannerButtons();
    if ($('#toast')) toast(err?.message || 'Could not update planner.');
  }
});
document.addEventListener('ayojon:plannerchange', ({ detail }) => {
  if (detail) {
    applyPlannerSummary(detail);
    syncPlannerButtons();
  }
});
$('.category-pills').addEventListener('click', event => {
  const button = event.target.closest('button');
  if (!button) return;
  selectCategory(button);
  search();
});
form.elements.query.addEventListener('input', () => {
  clearTimeout(typingTimer);
  typingTimer = setTimeout(search, 350);
});
form.addEventListener('change', event => {
  if (event.target.name !== 'query') search();
});
form.addEventListener('submit', event => {
  event.preventDefault();
  clearTimeout(typingTimer);
  search();
});
form.addEventListener('reset', () => {
  // The browser resets the inputs after this event runs, so search on the next tick.
  setTimeout(() => {
    selectCategory($('.category-pills button[data-category=""]'));
    search();
  });
});

document.addEventListener('ayojon:viewchange', async ({detail}) => {
  if (detail.view !== 'discover') return;
  if (!categoriesLoaded) await loadCategories();
  search();
});
