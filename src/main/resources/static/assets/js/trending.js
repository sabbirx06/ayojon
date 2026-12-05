import { api, escapeHtml } from './shared.js';
import { eventCard, hideBrokenPosters } from './event-card.js';

/* --- VIEW: trending this week (Tasnia, Sprint 2, F8) ---
 * Upcoming published events ranked by how many different people saved them in the last 7 days.
 */
export function createTrending({request = api, root = document, onRendered = () => {}}) {
  const $ = selector => root.querySelector(selector);
  let latest = 0;
  hideBrokenPosters($('#trending-events-grid'));

  function feedback(title, message = '') {
    $('#trending-events-grid').innerHTML = '';
    $('#trending-feedback').innerHTML = `<h2>${escapeHtml(title)}</h2>${message ? `<p>${escapeHtml(message)}</p>` : ''}`;
    $('#trending-feedback').hidden = false;
  }

  const saves = count => `${count} save${count === 1 ? '' : 's'} this week`;

  function card(item) {
    return eventCard(item.event, {
      image:`<span class="rank-chip" aria-label="Rank ${item.rank}">#${item.rank}</span>`,
      meta:`<span class="saves-badge">♥ ${escapeHtml(saves(item.weeklySaves))}</span>`,
    });
  }

  async function load({quiet = false} = {}) {
    const request_ = ++latest;
    if (!quiet) {
      $('#trending-count').textContent = '';
      feedback('Finding what people are saving…');
    }
    try {
      const items = await request('/api/events/trending');
      if (request_ !== latest) return;
      $('#trending-count').textContent = items.length ? `Top ${items.length}` : '';
      if (!items.length) {
        feedback('Nothing is trending yet.', 'When people save upcoming events with ♡, the most saved ones of the week show up here.');
        return;
      }
      $('#trending-feedback').hidden = true;
      $('#trending-events-grid').innerHTML = items.map(card).join('');
      onRendered();
    } catch (error) {
      if (request_ !== latest) return;
      feedback('Trending events could not be loaded.', error.message);
    }
  }

  /** Leaving the page makes any pending load stale. */
  function cancel() { latest++; }

  return {load, cancel};
}
