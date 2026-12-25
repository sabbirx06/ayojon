/* F19 (Sabbir): the "Recommended for you" cards on the Discover page. */
import { escapeHtml } from './shared.js';
import { shortDate, priceText, safeUrl } from './event-format.js';

/** Fills the box with one card per recommended event. */
export function showRecommendations(box, events) {
  if (events.length === 0) {
    box.textContent =
      'No matching recommendations yet. Save events to your collections to personalise this section.';
    return;
  }

  let html = '';
  for (const event of events) {
    html += recommendationCard(event);
  }
  box.innerHTML = html;
}

function recommendationCard(event) {
  // escapeHtml stops a title such as "<script>" from running as code.
  const id = Number(event.id);
  const title = escapeHtml(event.title);
  const posterUrl = safeUrl(event.posterUrl);

  let poster = '';
  if (posterUrl) {
    poster = `<img src="${escapeHtml(posterUrl)}" alt="" loading="lazy" width="700" height="438">`;
  }

  let verifiedBadge = '';
  if (event.verified) {
    verifiedBadge = '<span class="trust-badge">✧ Verified</span>';
  }

  return `
    <article class="event-card">
      <div class="event-image">
        ${poster}
        <span class="date-chip">${escapeHtml(shortDate(event.startTime))}</span>
        <button type="button" class="bookmark-button" data-bookmark="${id}" data-title="${title}"
          aria-pressed="false" aria-label="Save ${title} to your wishlist">♡</button>
      </div>
      <div class="event-card-body">
        <span class="event-category">${escapeHtml(event.category)}</span>
        <h3><a class="card-link" href="#event-detail?id=${id}">${title}</a></h3>
        <p class="event-location">${escapeHtml(event.venueName)} · ${escapeHtml(event.area)}</p>
        <p class="muted small">Based on categories you bookmarked</p>
        <div class="event-card-meta">
          <span class="event-price"><strong>${escapeHtml(priceText(event.price))}</strong></span>
          ${verifiedBadge}
        </div>
      </div>
    </article>`;
}
