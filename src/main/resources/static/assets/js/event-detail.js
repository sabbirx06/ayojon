/* F6 (Tasnia): the event page. It loads one event and shows its details.
   Each extra feature on this page has its own file:
     event-check-in.js  check-in button (F3)      event-reviews.js  ratings and reviews (F15)
     event-follow.js    follow button (F12)       event-verify.js   Verified badge (F7)
     event-planner.js   planner button (F10)      event-updates.js  change history (F17)
     vouchers.js        sponsor voucher (F4)      saved.js          bookmark buttons (F9) */
import { $, escapeHtml, api } from './shared.js';
import { schedule, priceText, safeUrl } from './event-format.js';
import { hideVoucher, showVoucher } from './vouchers.js';
import { setupCheckIn } from './event-check-in.js';
import { setupFollow } from './event-follow.js';
import { setupPlanner } from './event-planner.js';
import { setupReviews } from './event-reviews.js';
import { isAdmin, setupAdminVerify, showVerifiedBadge } from './event-verify.js';
import { loadUpdates } from './event-updates.js';

const defaultPoster = $('#event-poster').src;

let currentEvent = null; // the event on the screen
let voucherOnly = false; // true for #event-detail?demo=1, which shows only the voucher

// ==================== Opening the page ====================

document.addEventListener('ayojon:viewchange', (viewEvent) => {
  const { view, params } = viewEvent.detail;

  // Any page change, including leaving this page, cancels the older load.
  cancelPendingLoad();
  currentEvent = null;
  voucherOnly = false;
  hideVoucher();
  if (view !== 'event-detail') return;

  const id = params.get('id');
  showBackLink(id);

  if (!id && params.get('demo') === '1') {
    voucherOnly = true;
    showMessage('Demo event preview', 'Try claiming a sample sponsor voucher.');
    showVoucher({ demo: true });
    return;
  }

  const isNumber = /^\d+$/.test(id || '');
  if (!isNumber) {
    showMessage('Choose an event to see its details.', 'Open an event from the Discover page.');
    return;
  }
  loadEvent(id);
});

function showBackLink(id) {
  $('#event-back').href = id ? '#discover' : '#events';
  $('#event-back').textContent = id ? '← Back to Discover' : '← Back to Events';
}

/** Shows a message in place of the event, for example while it is loading. */
function showMessage(title, message = '') {
  const paragraph = message ? `<p>${escapeHtml(message)}</p>` : '';
  $('#event-detail-content').hidden = true;
  $('#event-detail-feedback').innerHTML = `
    <h2>${escapeHtml(title)}</h2>
    ${paragraph}
    <a class="btn btn-outline" href="#discover">Find events ↗</a>`;
  $('#event-detail-feedback').hidden = false;
}

// ==================== Loading the event ====================

// Only the newest load may change the page. Without this, a slow answer for an old event
// could replace the event that the user opened after it.
let latestLoad = 0;
let pendingRequest = null;

function cancelPendingLoad() {
  latestLoad++;
  if (pendingRequest) pendingRequest.abort();
  pendingRequest = null;
}

async function loadEvent(id) {
  cancelPendingLoad();
  const myLoad = latestLoad;
  const request = new AbortController(); // lets us cancel the request
  pendingRequest = request;
  showMessage('Loading event…');

  try {
    const event = await fetchEvent(id, request.signal);
    if (myLoad === latestLoad) showEvent(event);
  } catch (error) {
    if (myLoad === latestLoad) showMessage('This event could not be shown.', error.message);
  }

  if (pendingRequest === request) pendingRequest = null;
}

async function fetchEvent(id, signal) {
  try {
    return await api(`/api/events/${id}`, { signal });
  } catch (error) {
    // Unpublished events answer 404 here, but an admin may still look at them.
    const adminMayLook = document.documentElement.dataset.userRole === 'ADMIN';
    if (error.status !== 404 || !adminMayLook || signal.aborted) throw error;

    const adminEvent = await api(`/api/admin/events/${id}`, { signal });
    return fromAdminEvent(adminEvent);
  }
}

/** The admin URL uses other field names, so change them to the ones this page uses. */
function fromAdminEvent(adminEvent) {
  return {
    id: adminEvent.eventId,
    title: adminEvent.title,
    description: adminEvent.description,
    category: adminEvent.categoryName,
    area: adminEvent.areaName,
    venueName: adminEvent.venueName,
    venueAddress: adminEvent.venueAddress || adminEvent.venueName,
    startTime: (adminEvent.startTime || '').replace(' ', 'T'),
    endTime: (adminEvent.endTime || '').replace(' ', 'T'),
    price: 0,
    posterUrl: adminEvent.posterUrl,
    ticketUrl: adminEvent.ticketUrl,
    verified: Boolean(adminEvent.verified),
    organizerName: adminEvent.organizerName,
    status: adminEvent.status,
  };
}

// ==================== Showing the event ====================

function showEvent(event) {
  currentEvent = event;
  document.title = `${event.title} — Ayojon`;

  // textContent never runs HTML, so it is safe for text written by organizers.
  $('#event-poster').src = safeUrl(event.posterUrl) || defaultPoster;
  $('#event-poster').alt = `Poster for ${event.title}`;
  $('#event-category').textContent = event.category;
  $('#event-title').textContent = event.title;
  $('#event-organizer').textContent = `Organized by ${event.organizerName}`;
  $('#event-description').textContent =
    event.description || 'The organizer has not added a description yet.';
  $('#event-schedule').textContent = schedule(event.startTime, event.endTime);
  $('#event-venue').textContent = event.venueName;
  $('#event-address').textContent = event.venueAddress;
  $('#event-price').innerHTML = `<strong>${escapeHtml(priceText(event.price))}</strong>`;
  $('#event-cancelled-banner').hidden = !event.cancelled;
  showTicketLink(event);
  showVerifiedBadge(event);

  if (isPublished(event)) {
    loadUpdates(event, () => currentEvent === event);
  } else {
    showAdminPreview(event);
  }
  setupFeatures(event);

  $('#event-detail-feedback').hidden = true;
  $('#event-detail-content').hidden = false;

  // Lets the Bookmark, Calendar and Report buttons know which event is open.
  document.dispatchEvent(new CustomEvent('ayojon:eventshown', { detail: { event } }));
}

/** The parts that depend on who is logged in. They run again after login and logout. */
function setupFeatures(event) {
  const isStillShown = () => currentEvent === event;

  if (isPublished(event)) {
    setupCheckIn(event, isStillShown);
    setupFollow(event, isStillShown);
    setupPlanner(event, isStillShown);
    setupReviews(event, isStillShown);
  }
  setupAdminVerify(event, isStillShown);
  showVoucher();
}

/** The public URL only returns events people may see, and it sends no status. */
function isPublished(event) {
  return !event.status || event.status === 'PUBLISHED';
}

function showTicketLink(event) {
  const link = $('#event-ticket-link');
  const note = $('#event-ticket-note');
  const ticketUrl = safeUrl(event.ticketUrl);

  if (event.cancelled) {
    link.hidden = true;
    note.textContent = 'This event has been cancelled.';
  } else if (ticketUrl) {
    link.hidden = false;
    link.href = ticketUrl;
    note.textContent = 'Tickets are sold on the organizer’s official page.';
  } else {
    link.hidden = true;
    note.textContent = 'The organizer has not added a ticket link yet.';
  }
}

/** An admin is looking at an event that is not published, so its buttons are switched off. */
function showAdminPreview(event) {
  $('#event-check-in').disabled = true;
  $('#event-follow-btn').disabled = true;
  $('#event-planner-btn').disabled = true;
  $('#review-fieldset').disabled = true;
  $('#event-check-in-feedback').textContent = `Admin preview · Status: ${event.status}`;
  $('#review-form-legend').textContent = `Reviews unavailable while status is ${event.status}`;
}

// ==================== Reacting to the rest of the app ====================

// The user logged in or out, or checked in.
document.addEventListener('ayojon:sessionchange', () => {
  const eventIsOpen = currentEvent && !$('#event-detail-content').hidden;
  if (eventIsOpen) {
    setupFeatures(currentEvent);
  } else if (voucherOnly) {
    showVoucher({ demo: true });
  } else if (!currentEvent && !$('#event-detail-view').hidden && isAdmin()) {
    // The page opened before the login finished, so an admin preview may work now.
    const match = location.hash.match(/event-detail\?[^#]*\bid=(\d+)/);
    if (match) loadEvent(match[1]);
  }
});

// A notification arrived about the event on the screen, so load the new details.
document.addEventListener('ayojon:notification', (notificationEvent) => {
  const eventIsOpen = currentEvent && !$('#event-detail-content').hidden;
  if (eventIsOpen && notificationEvent.detail?.eventId === currentEvent.id) {
    loadEvent(currentEvent.id);
  }
});

// If the poster link is broken, show the default picture.
$('#event-poster').addEventListener('error', () => {
  if ($('#event-poster').src !== defaultPoster) $('#event-poster').src = defaultPoster;
});
