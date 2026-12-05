import { escapeHtml } from './shared.js';
import { shortDate, priceText, safeUrl } from './event-format.js';

/* --- COMPONENT: one event card (Tasnia). Used by Discover (F5), Trending (F8) and Saved (F9). --- */

/**
 * The ♡ button saves the event to the user's wishlist; bookmarks.js keeps every ♡ for the same
 * event in sync. `image` adds HTML over the picture (e.g. a rank), `meta` adds HTML next to the price
 * and `footer` adds HTML at the bottom of the card (e.g. a Remove button).
 */
export function eventCard(event, {image = '', meta = '', footer = ''} = {}) {
  const poster = safeUrl(event.posterUrl);
  const title = escapeHtml(event.title);
  return `
    <article class="event-card">
      <div class="event-image">
        ${poster ? `<img src="${escapeHtml(poster)}" alt="" width="700" height="438" loading="lazy">` : ''}
        <span class="date-chip">${escapeHtml(shortDate(event.startTime))}</span>
        ${image}
        <button class="bookmark-button" type="button" data-bookmark="${Number(event.id)}" data-title="${title}"
          aria-pressed="false" aria-label="Save ${title} to your wishlist">♡</button>
      </div>
      <div class="event-card-body">
        <span class="event-category">${escapeHtml(event.category)}</span>
        <h3><a class="card-link" href="#event-detail?id=${Number(event.id)}">${title}</a></h3>
        <p class="event-location">⌖ ${escapeHtml(event.venueName)}, ${escapeHtml(event.area)}</p>
        <div class="event-card-meta">
          <span class="event-price"><strong>${escapeHtml(priceText(event.price))}</strong></span>
          ${event.verified ? '<span class="trust-badge">✧ Verified</span>' : ''}
          ${meta}
        </div>
        ${footer}
      </div>
    </article>`;
}

/** A broken poster link shows the plain card background instead of a broken image. */
export function hideBrokenPosters(grid) {
  grid.addEventListener('error', event => {
    if (event.target.tagName === 'IMG') event.target.remove();
  }, true);
}
