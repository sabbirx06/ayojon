/* F5 (Tasnia): search and filters on the Discover page.
   Each result also has an "Add to Planner" button (F10). */
import { $, $$, escapeHtml, api, toast } from './shared.js';
import { eventCard, hideBrokenPosters } from './event-card.js';

const form = $('#discover-filters');
const resultsGrid = $('#search-results-grid');

let categoriesLoaded = false;
let searchNumber = 0; // the newest search; older answers are ignored
let typingTimer;

// ==================== Search ====================

/** Turns the form into "q=music&city=Dhaka". Empty filters are left out. */
function searchParams() {
  const filters = {
    q: form.elements.query.value.trim(),
    categoryId: selectedCategory(),
    city: form.elements.city.value,
    from: form.elements.from.value,
    until: form.elements.until.value,
    price: form.elements.price.value,
  };

  const params = new URLSearchParams();
  for (const [name, value] of Object.entries(filters)) {
    if (value) params.set(name, value);
  }
  return params;
}

async function search() {
  searchNumber++;
  const thisSearch = searchNumber;
  $('#search-count').textContent = 'Searching…';
  showMessage('Finding events…');

  try {
    // Both requests run at the same time. The search still works if the planner cannot be loaded.
    const [events, planner] = await Promise.all([
      api(`/api/events?${searchParams()}`),
      api('/api/planner').catch(() => null),
    ]);
    if (thisSearch !== searchNumber) return; // a newer search has started

    if (planner) rememberPlanner(planner);
    showResults(events);
  } catch (error) {
    if (thisSearch !== searchNumber) return;
    $('#search-count').textContent = '';
    showMessage('Events could not be loaded.', error.message);
  }
}

function showResults(events) {
  const countText = events.length === 1 ? '1 event' : `${events.length} events`;
  $('#search-count').textContent = `${countText} found`;

  if (events.length === 0) {
    showMessage(
      'No events match these filters.',
      'Try another keyword, a different city or wider dates, or clear the filters.',
    );
    return;
  }
  $('#search-feedback').hidden = true;
  resultsGrid.innerHTML = events.map(discoverCard).join('');
  document.dispatchEvent(new CustomEvent('ayojon:cardsrendered')); // fills in the ♡ buttons
}

function discoverCard(event) {
  const notVerified = '<span class="badge badge-unverified">Not verified</span>';
  return eventCard(event, {
    meta: event.verified ? '' : notVerified,
    footer: `<div class="card-actions card-actions-single">${plannerButton(event.id)}</div>`,
  });
}

/** Shows a message in place of the results. */
function showMessage(title, text = '') {
  resultsGrid.innerHTML = '';
  $('#search-feedback').innerHTML = `<h2>${escapeHtml(title)}</h2>`;
  if (text) $('#search-feedback').innerHTML += `<p>${escapeHtml(text)}</p>`;
  $('#search-feedback').hidden = false;
}

// ==================== Category buttons ====================

async function loadCategories() {
  try {
    const categories = await api('/api/events/categories');
    let html = '';
    for (const category of categories) {
      html += `<button type="button" data-category="${category.id}" aria-pressed="false">${escapeHtml(category.name)}</button>`;
    }
    $('.category-pills').insertAdjacentHTML('beforeend', html);
    categoriesLoaded = true;
  } catch {
    // Search works without them. They are tried again when Discover opens the next time.
  }
}

function selectedCategory() {
  return $('.category-pills button.active')?.dataset.category || '';
}

function selectCategory(chosenButton) {
  for (const button of $$('.category-pills button')) {
    const isChosen = button === chosenButton;
    button.classList.toggle('active', isChosen);
    button.setAttribute('aria-pressed', String(isChosen));
  }
}

// ==================== F10 "Add to Planner" on each card ====================

let plannedIds = new Set(); // events in the user's planner
let overlappingIds = new Set(); // planned events that overlap with another one

function rememberPlanner(planner) {
  plannedIds = new Set(planner.events.map((event) => event.eventId));
  overlappingIds = new Set(planner.conflictingEventIds);
}

function plannerButton(eventId) {
  const inPlanner = plannedIds.has(eventId);
  const overlaps = inPlanner && overlappingIds.has(eventId);

  let label = 'Add to Planner';
  if (inPlanner) label = '✓ In Planner';
  if (overlaps) label = '⚠ In Planner · Overlap';

  return `<button type="button" class="planner-card-btn${overlaps ? ' has-overlap' : ''}"
    data-event-id="${eventId}" data-in-planner="${inPlanner}" aria-pressed="${inPlanner}">${label}</button>`;
}

function redrawPlannerButtons() {
  for (const button of resultsGrid.querySelectorAll('.planner-card-btn')) {
    const hadFocus = button === document.activeElement;
    const box = button.parentElement;
    box.innerHTML = plannerButton(Number(button.dataset.eventId));
    if (hadFocus) box.firstElementChild.focus(); // keyboard users stay on the same button
  }
}

async function changePlanner(button) {
  const eventId = Number(button.dataset.eventId);
  const inPlanner = button.dataset.inPlanner === 'true';
  button.textContent = inPlanner ? 'Removing…' : 'Adding…';
  button.setAttribute('aria-disabled', 'true');

  try {
    const answer = await api(`/api/planner/events/${eventId}`, {
      method: inPlanner ? 'DELETE' : 'POST',
    });
    // The Planner page and this page both listen for this event.
    document.dispatchEvent(new CustomEvent('ayojon:plannerchange', { detail: answer.planner }));
    toast(answer.message);
  } catch (error) {
    if (error.status === 401) {
      location.hash = '#login';
      return;
    }
    redrawPlannerButtons();
    toast(error.message || 'Could not update planner.');
  }
}

resultsGrid.addEventListener('click', (event) => {
  const button = event.target.closest('.planner-card-btn');
  if (button && button.getAttribute('aria-disabled') !== 'true') changePlanner(button);
});

document.addEventListener('ayojon:plannerchange', ({ detail: planner }) => {
  if (!planner) return;
  rememberPlanner(planner);
  redrawPlannerButtons();
});

// ==================== When to search ====================

// While typing, wait until the user stops for 350 ms.
form.elements.query.addEventListener('input', () => {
  clearTimeout(typingTimer);
  typingTimer = setTimeout(search, 350);
});

form.addEventListener('change', (event) => {
  if (event.target.name !== 'query') search();
});

form.addEventListener('submit', (event) => {
  event.preventDefault(); // stop the browser from reloading the page
  clearTimeout(typingTimer);
  search();
});

// The browser empties the fields after this event, so setTimeout waits for that.
form.addEventListener('reset', () => {
  setTimeout(() => {
    selectCategory($('.category-pills button[data-category=""]'));
    search();
  });
});

$('.category-pills').addEventListener('click', (event) => {
  const button = event.target.closest('button');
  if (!button) return;
  selectCategory(button);
  search();
});

document.addEventListener('ayojon:viewchange', async ({ detail }) => {
  if (detail.view !== 'discover') return;
  if (!categoriesLoaded) await loadCategories();
  search();
});

hideBrokenPosters(resultsGrid);
