/* The event card (Tasnia). Discover (F5), Nearby (F1), Trending (F8) and Saved (F9) all use it. */
import { escapeHtml } from './shared.js';
import { shortDate, priceText, safeUrl } from './event-format.js';

/**
 * Returns the HTML of one card. The three extras are optional HTML:
 *   image   shown on the picture, for example a rank
 *   meta    shown next to the price
 *   footer  shown at the bottom, for example a button
 */
export function eventCard(event, { image = '', meta = '', footer = '' } = {}) {
  const title = escapeHtml(event.title);

  let poster = '';
  const posterUrl = safeUrl(event.posterUrl);
  if (posterUrl) {
    poster = `<img src="${escapeHtml(posterUrl)}" alt="" width="700" height="438" loading="lazy">`;
  }

  // Only the Nearby search (F1) sends a distance.
  let distance = '';
  if (event.distanceKm != null) distance = ` · ${event.distanceKm} km away`;

  const verified = event.verified ? '<span class="trust-badge">✧ Verified</span>' : '';

  return `
    <article class="event-card">
      <div class="event-image">
        ${poster}
        <span class="date-chip">${escapeHtml(shortDate(event.startTime))}</span>
        ${image}
        <button class="bookmark-button" type="button" data-bookmark="${Number(event.id)}" data-title="${title}"
          aria-pressed="false" aria-label="Save ${title} to your wishlist">♡</button>
      </div>
      <div class="event-card-body">
        <span class="event-category">${escapeHtml(event.category)}</span>
        <h3><a class="card-link" href="#event-detail?id=${Number(event.id)}">${title}</a></h3>
        <p class="event-location">⌖ ${escapeHtml(event.venueName)}, ${escapeHtml(event.area)}${escapeHtml(distance)}</p>
        <div class="event-card-meta">
          <span class="event-price"><strong>${escapeHtml(priceText(event.price))}</strong></span>
          ${verified}
          ${meta}
        </div>
        ${footer}
      </div>
    </article>`;
}

/** Removes a picture that cannot be loaded, so the card shows its plain background. */
export function hideBrokenPosters(grid) {
  function removeBrokenImage(event) {
    if (event.target.tagName === 'IMG') event.target.remove();
  }
  // "true" is needed because error events do not travel up from the image to the grid.
  grid.addEventListener('error', removeBrokenImage, true);
}
