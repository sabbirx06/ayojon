/* F15 (Nawshin): ratings and written reviews on the event page.
   Only people who checked in can write one, and only one per event. */
import { $, api, escapeHtml } from './shared.js';
import { countText } from './attendance-places.js';

const MAX_REVIEW_LENGTH = 500;

/** isStillShown() is false once the user has opened another event or left the page. */
export async function setupReviews(event, isStillShown) {
  const form = $('#review-form');
  const fieldset = $('#review-fieldset');
  const legend = $('#review-form-legend');
  const feedback = $('#review-feedback');

  form.reset();
  form.onsubmit = null;
  fieldset.disabled = true;
  legend.textContent = 'Loading review eligibility…';
  feedback.textContent = '';

  let summary;
  try {
    summary = await api(`/api/events/${event.id}/reviews`);
  } catch (error) {
    if (!isStillShown()) return;
    showSummary(null);
    if (error.status === 401) {
      legend.textContent = 'Log in and check in to publish a review';
    } else {
      legend.textContent = 'Reviews are temporarily unavailable';
      if (error.status) feedback.textContent = error.message;
    }
    return;
  }
  if (!isStillShown()) return;

  showSummary(summary);

  if (summary.hasReviewed) {
    legend.textContent = 'You have already published a review for this event';
    feedback.textContent = 'Thank you for sharing your feedback.';
    return;
  }
  if (!summary.canReview) {
    legend.textContent = 'Check in to this event first to publish a rating and review';
    return;
  }

  fieldset.disabled = false;
  legend.textContent = 'Share your experience';
  form.onsubmit = (submitEvent) => {
    submitEvent.preventDefault(); // stop the browser from reloading the page
    if (isStillShown()) publishReview(event, isStillShown);
  };
}

async function publishReview(event, isStillShown) {
  const form = $('#review-form');
  const feedback = $('#review-feedback');
  const button = $('#review-submit-btn');
  const rating = Number(form.elements.rating?.value);
  const reviewText = form.elements.review.value.trim();

  if (!Number.isInteger(rating) || rating < 1 || rating > 5) {
    feedback.textContent = 'Please choose a numerical rating from 1 to 5.';
    return;
  }
  if (reviewText.length === 0 || reviewText.length > MAX_REVIEW_LENGTH) {
    feedback.textContent = `Please write a brief review (1–${MAX_REVIEW_LENGTH} characters).`;
    return;
  }

  button.disabled = true;
  feedback.textContent = 'Publishing review…';
  try {
    await api(`/api/events/${event.id}/reviews`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ rating, reviewText }),
    });
    if (!isStillShown()) return;
    await setupReviews(event, isStillShown); // load again to show the new review
  } catch (error) {
    if (error.status === 401) {
      window.location.hash = '#login';
      return;
    }
    feedback.textContent = error.message || 'Could not publish review.';
  } finally {
    button.disabled = false;
  }
}

// ==================== Showing the reviews ====================

/** summary is null when the reviews could not be loaded. */
function showSummary(summary) {
  const total = summary?.totalReviews || 0;
  const average = Number(summary?.averageRating || 0);

  if (total === 0) {
    $('#reviews-summary-count').textContent = 'No reviews yet';
    $('#rating-average').textContent = '— ☆';
    $('#rating-summary-text').textContent = 'Be the first attendee to review after checking in.';
  } else {
    $('#reviews-summary-count').textContent = countText(total, 'review');
    $('#rating-average').textContent = `${average.toFixed(1)} ★`;
    $('#rating-summary-text').textContent =
      `Based on ${countText(total, 'verified attendee review')}.`;
  }

  $('#rating-bars').innerHTML = ratingBars(summary?.ratingCounts || {}, total);
  $('#event-reviews-list').innerHTML = reviewCards(summary?.reviews || []);
}

/** One bar for each rating from 5 stars down to 1. */
function ratingBars(ratingCounts, total) {
  let html = '';
  for (let star = 5; star >= 1; star--) {
    const count = ratingCounts[star] || 0;
    const percent = total === 0 ? 0 : Math.round((count * 100) / total);
    html += `
      <div class="rating-bar-row">
        <span>${star} ★</span>
        <div class="rating-bar-track">
          <div class="rating-bar-fill" style="width:${percent}%"></div>
        </div>
        <span class="muted small">${count}</span>
      </div>`;
  }
  return html;
}

function reviewCards(reviews) {
  if (reviews.length === 0) {
    return '<p class="muted small" style="margin-top:20px;">No written reviews yet.</p>';
  }

  let html = '';
  for (const review of reviews) {
    const stars = '★'.repeat(review.rating) + '☆'.repeat(5 - review.rating);
    html += `
      <article class="review-card">
        <div class="review-card-header">
          <div>
            <strong>${escapeHtml(review.reviewerName || 'Attendee')}</strong>
            <span class="review-stars" aria-label="${review.rating} out of 5 stars">${stars} (${review.rating}/5)</span>
          </div>
          <span class="muted small">${escapeHtml(reviewDate(review.createdAt))}</span>
        </div>
        <p class="review-body">${escapeHtml(review.reviewText)}</p>
      </article>`;
  }
  return html;
}

/** Review times are saved in UTC. If the text has no time zone, add "Z", which means UTC. */
function reviewDate(value) {
  if (!value) return '';
  const hasTimeZone = /[zZ]$|[+-]\d{2}:?\d{2}$/.test(value);
  const date = new Date(hasTimeZone ? value : `${value}Z`);
  if (Number.isNaN(date.getTime())) return '';
  return date.toLocaleDateString('en-GB', {
    timeZone: 'Asia/Dhaka',
    day: 'numeric',
    month: 'short',
    year: 'numeric',
  });
}
