import { $, escapeHtml, api } from './shared.js';
import { schedule, shortDate, priceText, safeUrl } from './event-format.js';
import { hideVoucher, showVoucher } from './vouchers.js';

/* --- VIEW: event detail profile (Tasnia, Sprint 1, F6) --- */
const defaultPoster = $('#event-poster').src;
let currentEvent = null;
let demoVoucher = false;

async function updateAttendanceCount(eventId) {
  try {
    const countEl = $('#event-attendance-count');
    if (!countEl) return;
    const res = await api(`/api/attendance/events/${eventId}/count`);
    const count = res?.attendanceCount || 0;
    countEl.textContent = count === 1 ? '1 attendee checked in' : `${count} attendees checked in`;
  } catch {
    const countEl = $('#event-attendance-count');
    if (countEl) countEl.textContent = '';
  }
}

async function setupCheckIn(event) {
  currentEvent = event;
  const btn = $('#event-check-in');
  const feedback = $('#event-check-in-feedback');
  if (!btn) return;
  if (feedback) feedback.textContent = '';
  btn.onclick = null;

  updateAttendanceCount(event.id);

  // Nora, F5: nobody can check in to a cancelled event.
  if (event.cancelled) {
    btn.disabled = true;
    btn.textContent = 'Event cancelled';
    return;
  }

  try {
    const status = await api(`/api/attendance/events/${event.id}/status`);
    if (currentEvent !== event) return;
    if (status?.checkedIn) {
      btn.disabled = true;
      btn.textContent = '✔ Checked In';
      if (feedback) feedback.textContent = 'You have checked in to this event.';
      return;
    }
  } catch {
    // Not logged in or status endpoint unavailable
  }

  if (currentEvent !== event) return;
  btn.disabled = false;
  btn.textContent = '✔ Check In to Event';
  btn.onclick = async () => {
    btn.disabled = true;
    btn.textContent = 'Checking in…';
    if (feedback) feedback.textContent = '';
    try {
      await api('/api/attendance/check-in', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ eventId: event.id })
      });
      btn.textContent = '✔ Checked In';
      if (feedback) feedback.textContent = 'Check-in recorded!';
      updateAttendanceCount(event.id);
      document.dispatchEvent(new CustomEvent('ayojon:sessionchange'));
    } catch (err) {
      if (err.status === 401 || (err.message && err.message.toLowerCase().includes('unauthorized'))) {
        window.location.hash = '#login';
        return;
      }
      if (err.message && err.message.includes('Already checked in')) {
        btn.textContent = '✔ Checked In';
        if (feedback) feedback.textContent = 'You have already checked in.';
      } else {
        btn.disabled = false;
        btn.textContent = '✔ Check In to Event';
        if (feedback) feedback.textContent = err.message || 'Check-in failed. Please try again.';
      }
    }
  };
}

async function setupFollow(event) {
  const btn = $('#event-follow-btn');
  const feedback = $('#event-follow-feedback');
  const countEl = $('#event-follower-count');
  if (!btn) return;
  if (feedback) feedback.textContent = '';
  if (countEl) countEl.textContent = '';
  btn.onclick = null;
  btn.disabled = true;

  const updateCount = count => {
    if (!countEl) return;
    const total = count || 0;
    countEl.textContent = total === 1 ? '1 follower receiving live updates' : `${total} followers receiving live updates`;
  };

  let following = false;
  try {
    const status = await api(`/api/events/${event.id}/follow`);
    if (currentEvent !== event) return;
    following = Boolean(status?.following);
    updateCount(status?.followerCount);
  } catch (err) {
    if (currentEvent !== event) return;
    if (feedback && err?.status && err.status !== 401) {
      feedback.textContent = err.message || 'Follow status unavailable.';
    }
  }

  if (currentEvent !== event) return;
  const renderBtn = () => {
    btn.disabled = false;
    btn.textContent = following ? '✓ Following Updates' : '🔔 Follow Event Updates';
    btn.setAttribute('aria-pressed', String(following));
  };
  renderBtn();

  btn.onclick = async () => {
    btn.disabled = true;
    if (feedback) feedback.textContent = '';
    try {
      const res = await api(`/api/events/${event.id}/follow`, {
        method: following ? 'DELETE' : 'POST'
      });
      if (currentEvent !== event) return;
      following = Boolean(res?.following);
      updateCount(res?.followerCount);
      if (feedback) feedback.textContent = res?.message || (following ? 'Following this event.' : 'Unfollowed event.');
      renderBtn();
      document.dispatchEvent(new CustomEvent('ayojon:followchange', { detail: { eventId: event.id, following } }));
    } catch (err) {
      if (err.status === 401) {
        window.location.hash = '#login';
        return;
      }
      renderBtn();
      if (feedback) feedback.textContent = err.message || 'Could not update follow preference.';
    }
  };
}

function formatReviewDate(raw) {
  if (!raw) return '';
  const hasZone = /[zZ]$|[+-]\d{2}:?\d{2}$/.test(raw);
  const date = new Date(hasZone ? raw : `${raw}Z`);
  if (Number.isNaN(date.getTime())) return '';
  return date.toLocaleDateString('en-GB', {
    timeZone: 'Asia/Dhaka',
    day: 'numeric',
    month: 'short',
    year: 'numeric'
  });
}

function renderReviewsSummary(summary) {
  const countEl = $('#reviews-summary-count');
  const avgEl = $('#rating-average');
  const textEl = $('#rating-summary-text');
  const barsEl = $('#rating-bars');
  const listEl = $('#event-reviews-list');

  const total = summary?.totalReviews || 0;
  const avg = Number(summary?.averageRating || 0);
  const counts = summary?.ratingCounts || {};

  if (countEl) {
    countEl.textContent = total === 0 ? 'No reviews yet' : total === 1 ? '1 review' : `${total} reviews`;
  }
  if (avgEl) {
    avgEl.textContent = total > 0 ? `${avg.toFixed(1)} ★` : '— ☆';
  }
  if (textEl) {
    textEl.textContent = total > 0
      ? `Based on ${total} verified attendee review${total === 1 ? '' : 's'}.`
      : 'Be the first attendee to review after checking in.';
  }
  if (barsEl) {
    barsEl.innerHTML = [5, 4, 3, 2, 1].map(star => {
      const count = counts[star] ?? counts[String(star)] ?? 0;
      const pct = total > 0 ? Math.round((count * 100) / total) : 0;
      return `
        <div class="rating-bar-row">
          <span>${star} ★</span>
          <div class="rating-bar-track"><div class="rating-bar-fill" style="width:${pct}%"></div></div>
          <span class="muted small">${count}</span>
        </div>`;
    }).join('');
  }
  if (listEl) {
    const items = Array.isArray(summary?.reviews) ? summary.reviews : [];
    if (!items.length) {
      listEl.innerHTML = '<p class="muted small" style="margin-top:20px;">No written reviews yet.</p>';
    } else {
      listEl.innerHTML = items.map(r => `
        <article class="review-card">
          <div class="review-card-header">
            <div>
              <strong>${escapeHtml(r.reviewerName || 'Attendee')}</strong>
              <span class="review-stars" aria-label="${r.rating} out of 5 stars">${'★'.repeat(r.rating)}${'☆'.repeat(5 - r.rating)} (${r.rating}/5)</span>
            </div>
            <span class="muted small">${escapeHtml(formatReviewDate(r.createdAt))}</span>
          </div>
          <p class="review-body">${escapeHtml(r.reviewText)}</p>
        </article>`).join('');
    }
  }
}

async function setupReviews(event) {
  const container = $('#event-reviews-container');
  if (!container) return;

  const form = $('#review-form');
  const fieldset = $('#review-fieldset');
  const legend = $('#review-form-legend');
  const feedback = $('#review-feedback');
  const submitBtn = $('#review-submit-btn');

  if (form) form.reset();
  if (feedback) feedback.textContent = '';
  if (fieldset) fieldset.disabled = true;
  if (legend) legend.textContent = 'Loading review eligibility…';
  if (form) form.onsubmit = null;

  let summary = null;
  try {
    summary = await api(`/api/events/${event.id}/reviews`);
    if (currentEvent !== event) return;
    renderReviewsSummary(summary);
  } catch (err) {
    if (currentEvent !== event) return;
    renderReviewsSummary(null);
    if (legend) legend.textContent = err?.status === 401
      ? 'Log in and check in to publish a review'
      : 'Reviews are temporarily unavailable';
    if (feedback && err?.status && err.status !== 401) {
      feedback.textContent = err.message || 'Could not load reviews.';
    }
    return;
  }

  if (summary.hasReviewed) {
    if (fieldset) fieldset.disabled = true;
    if (legend) legend.textContent = 'You have already published a review for this event';
    if (feedback) feedback.textContent = 'Thank you for sharing your feedback.';
    return;
  }

  if (!summary.canReview) {
    if (fieldset) fieldset.disabled = true;
    if (legend) legend.textContent = 'Check in to this event first to publish a rating and review';
    return;
  }

  if (fieldset) fieldset.disabled = false;
  if (legend) legend.textContent = 'Share your experience';
  if (!form) return;

  form.onsubmit = async e => {
    e.preventDefault();
    if (currentEvent !== event) return;

    const ratingValue = Number(form.elements.rating?.value);
    const reviewText = form.elements.review?.value?.trim() || '';
    if (!Number.isInteger(ratingValue) || ratingValue < 1 || ratingValue > 5) {
      if (feedback) feedback.textContent = 'Please choose a numerical rating from 1 to 5.';
      return;
    }
    if (!reviewText || reviewText.length > 500) {
      if (feedback) feedback.textContent = 'Please write a brief review (1–500 characters).';
      return;
    }

    if (submitBtn) submitBtn.disabled = true;
    if (feedback) feedback.textContent = 'Publishing review…';
    try {
      await api(`/api/events/${event.id}/reviews`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ rating: ratingValue, reviewText })
      });
      if (currentEvent !== event) return;
      await setupReviews(event);
    } catch (err) {
      if (err?.status === 401) {
        window.location.hash = '#login';
        return;
      }
      if (feedback) feedback.textContent = err?.message || 'Could not publish review.';
    } finally {
      if (submitBtn) submitBtn.disabled = false;
    }
  };
}

// Nora, F5: the public history of changes to this event (newest first).
async function loadUpdates(event) {
  const section = $('#event-updates');
  const list = $('#event-updates-list');
  if (!section || !list) return;
  section.hidden = true;
  list.innerHTML = '';
  try {
    const changes = await api(`/api/events/${event.id}/changes`);
    if (currentEvent !== event || !changes.length) return;
    list.innerHTML = changes.map(change => `
      <li>
        <strong>${escapeHtml(shortDate(change.changedAt))}</strong>
        <span>${escapeHtml(change.description)}</span>
      </li>`).join('');
    section.hidden = false;
  } catch {
    // The page works without the history; the section simply stays hidden.
  }
}

// Only the most recent load may change the page. Leaving the page, or opening a missing or
// invalid id, cancels the pending load, so a late response can never replace the newer screen
// or overwrite another page's title.
let latestLoad = 0;
let pending = null;

function cancelPendingLoad() {
  latestLoad++;
  pending?.abort();
  pending = null;
}

function showFeedback(title, message) {
  $('#event-detail-content').hidden = true;
  $('#event-detail-feedback').innerHTML = `<h2>${escapeHtml(title)}</h2>${message ? `<p>${escapeHtml(message)}</p>` : ''}
    <a class="btn btn-outline" href="#discover">Find events ↗</a>`;
  $('#event-detail-feedback').hidden = false;
}

function render(event) {
  document.title = `${event.title} — Ayojon`;
  $('#event-poster').src = safeUrl(event.posterUrl) || defaultPoster;
  $('#event-poster').alt = `Poster for ${event.title}`;
  $('#event-category').textContent = event.category;
  $('#event-title').textContent = event.title;
  $('#event-organizer').textContent = `Organized by ${event.organizerName}`;
  const verifiedBadge = $('#event-verified');
  verifiedBadge.textContent = event.verified ? '✧ Verified' : 'Not verified yet';
  verifiedBadge.className = event.verified ? 'badge badge-verified' : 'badge';
  verifiedBadge.title = event.verified
    ? 'Authenticated Verified trust badge issued by an Ayojon Admin'
    : 'This event has not been verified by an admin yet';
  $('#event-description').textContent = event.description || 'The organizer has not added a description yet.';
  $('#event-schedule').textContent = schedule(event.startTime, event.endTime);
  $('#event-venue').textContent = event.venueName;
  $('#event-address').textContent = event.venueAddress;
  $('#event-price').innerHTML = `<strong>${escapeHtml(priceText(event.price))}</strong>`;

  const ticketUrl = event.cancelled ? null : safeUrl(event.ticketUrl);
  $('#event-ticket-link').hidden = !ticketUrl;
  if (ticketUrl) $('#event-ticket-link').href = ticketUrl;
  $('#event-ticket-note').textContent = event.cancelled
    ? 'This event has been cancelled.'
    : ticketUrl
      ? 'Tickets are sold on the organizer’s official page.'
      : 'The organizer has not added a ticket link yet.';

  const cancelledBanner = $('#event-cancelled-banner');
  if (cancelledBanner) cancelledBanner.hidden = !event.cancelled;

  setupCheckIn(event);
  loadUpdates(event);
  setupFollow(event);
  setupReviews(event);
  showVoucher();

  $('#event-detail-feedback').hidden = true;
  $('#event-detail-content').hidden = false;
  // Lets the Bookmark and "Save to a collection" buttons (saved.js, F9) act on this event.
  document.dispatchEvent(new CustomEvent('ayojon:eventshown', {detail:{event}}));
}

document.addEventListener('ayojon:sessionchange', () => {
  if (currentEvent && !$('#event-detail-content').hidden) {
    setupCheckIn(currentEvent);
    setupFollow(currentEvent);
    setupReviews(currentEvent);
    showVoucher();
  } else if (demoVoucher) {
    showVoucher({demo:true});
  }
});

document.addEventListener('ayojon:notification', ({ detail }) => {
  if (currentEvent && detail?.eventId === currentEvent.id && !$('#event-detail-content').hidden) {
    load(currentEvent.id);
  }
});

async function load(id) {
  cancelPendingLoad();
  const request = latestLoad;
  const controller = pending = new AbortController();
  showFeedback('Loading event…');
  try {
    const event = await api(`/api/events/${id}`, {signal:controller.signal});
    if (request === latestLoad) render(event);
  } catch (error) {
    if (request === latestLoad && !controller.signal.aborted) showFeedback('This event could not be shown.', error.message);
  } finally {
    if (pending === controller) pending = null;
  }
}

// A dead poster link falls back to the default picture instead of a broken image.
$('#event-poster').addEventListener('error', () => {
  if ($('#event-poster').src !== defaultPoster) $('#event-poster').src = defaultPoster;
});

document.addEventListener('ayojon:viewchange', ({detail}) => {
  cancelPendingLoad(); // any navigation, including leaving this page, makes an older load stale
  currentEvent = null;
  demoVoucher = false;
  hideVoucher();
  if (detail.view !== 'event-detail') return;
  const id = detail.params.get('id');
  $('#event-back').href = id ? '#discover' : '#events';
  $('#event-back').textContent = id ? '← Back to Discover' : '← Back to Events';
  if (!id && detail.params.get('demo') === '1') {
    demoVoucher = true;
    showFeedback('Demo event preview', 'Try claiming a sample sponsor voucher.');
    showVoucher({demo:true});
    return;
  }
  if (!/^\d+$/.test(id || '')) {
    showFeedback('Choose an event to see its details.', 'Open an event from the Discover page.');
    return;
  }
  load(id);
});