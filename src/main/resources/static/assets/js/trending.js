/* F8 (Tasnia): trending events on the Events page.
   The server ranks events by how many different people saved them in the last 7 days. */
import { api, escapeHtml } from './shared.js';
import { eventCard, hideBrokenPosters } from './event-card.js';

/** onRendered runs after new cards are on the page. The tests replace request and root. */
export function createTrending({ request = api, root = document, onRendered = () => {} }) {
  const grid = root.querySelector('#trending-events-grid');
  const count = root.querySelector('#trending-count');
  const messageBox = root.querySelector('#trending-feedback');
  let loadNumber = 0; // the newest load; older answers are ignored

  hideBrokenPosters(grid);

  /** With quiet, the old cards stay on the page until the new ones arrive. */
  async function load({ quiet = false } = {}) {
    loadNumber++;
    const thisLoad = loadNumber;
    if (!quiet) {
      count.textContent = '';
      showMessage('Finding what people are saving…');
    }

    try {
      const items = await request('/api/events/trending');
      if (thisLoad !== loadNumber) return;
      showItems(items);
    } catch (error) {
      if (thisLoad !== loadNumber) return;
      showMessage('Trending events could not be loaded.', error.message);
    }
  }

  function showItems(items) {
    if (items.length === 0) {
      count.textContent = '';
      showMessage(
        'Nothing is trending yet.',
        'When people save upcoming events with ♡, the most saved ones of the week show up here.',
      );
      return;
    }
    count.textContent = `Top ${items.length}`;
    messageBox.hidden = true;
    grid.innerHTML = items.map(trendingCard).join('');
    onRendered();
  }

  function trendingCard(item) {
    const saves = item.weeklySaves === 1 ? '1 save' : `${item.weeklySaves} saves`;
    return eventCard(item.event, {
      image: `<span class="rank-chip" aria-label="Rank ${item.rank}">#${item.rank}</span>`,
      meta: `<span class="saves-badge">♥ ${saves} this week</span>`,
    });
  }

  function showMessage(title, text = '') {
    grid.innerHTML = '';
    messageBox.innerHTML = `<h2>${escapeHtml(title)}</h2>`;
    if (text) messageBox.innerHTML += `<p>${escapeHtml(text)}</p>`;
    messageBox.hidden = false;
  }

  /** Called when the user leaves the page: an answer that is still on its way is ignored. */
  function cancel() {
    loadNumber++;
  }

  return { load, cancel };
}
