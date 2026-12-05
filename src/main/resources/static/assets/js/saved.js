import { $ } from './shared.js';
import { currentUser } from './auth.js';
import { createBookmarks } from './bookmarks.js';
import { createTrending } from './trending.js';
import { createSavedPage } from './saved-page.js';

/* --- WIRING: bookmarks (F9) and trending (F8), Tasnia, Sprint 2 ---
 * Connects the ♡ buttons, the Saved page, the Events page trending list and the
 * event detail page's Bookmark / "Save to a collection" buttons to the rest of the app.
 */
const getUser = () => currentUser;
export const bookmarks = createBookmarks({getUser});
const trending = createTrending({onRendered:() => bookmarks.paint()});
const saved = createSavedPage({getUser, store:bookmarks});
let shownEvent = null;      // the published event open on the detail page
let trendingVisible = false;
let trendingTimer;

// Every ♡ button (cards and the detail page) toggles the wishlist.
document.addEventListener('click', event => {
  const button = event.target.closest('[data-bookmark]');
  if (!button) return;
  event.preventDefault();
  if (!currentUser) { location.hash = 'login'; return; }
  bookmarks.toggle(button.dataset.bookmark);
});

function resetDetailButtons() {
  shownEvent = null;
  const bookmark = $('#event-bookmark');
  delete bookmark.dataset.bookmark;
  bookmark.disabled = true;
  bookmark.textContent = '♡ Bookmark';
  bookmark.setAttribute('aria-pressed', 'false');
  $('#event-save-collection').disabled = true;
}

// event-detail.js announces each published event it shows.
document.addEventListener('ayojon:eventshown', ({detail}) => {
  shownEvent = {id:detail.event.id, title:detail.event.title};
  $('#event-bookmark').dataset.bookmark = shownEvent.id;
  $('#event-bookmark').dataset.title = shownEvent.title;
  $('#event-save-collection').disabled = false;
  bookmarks.paint();
});
$('#event-save-collection').addEventListener('click', () => {
  if (!currentUser) { location.hash = 'login'; return; }
  saved.openPicker(shownEvent);
});

document.addEventListener('ayojon:viewchange', ({detail}) => {
  resetDetailButtons();
  trendingVisible = detail.view === 'events';
  if (trendingVisible) trending.load(); else trending.cancel();
  if (detail.view === 'saved') saved.show(detail.params); else saved.leave();
});

document.addEventListener('ayojon:cardsrendered', () => bookmarks.paint());
document.addEventListener('ayojon:sessionchange', () => bookmarks.refresh());
document.addEventListener('ayojon:bookmarkschange', () => {
  saved.onBookmarksChange();
  // A save can move an event up or down the trending list; wait for quick clicks to settle.
  clearTimeout(trendingTimer);
  if (trendingVisible) trendingTimer = setTimeout(() => trendingVisible && trending.load({quiet:true}), 600);
});
resetDetailButtons();
