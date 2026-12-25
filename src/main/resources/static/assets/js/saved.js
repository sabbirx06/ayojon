/* F9 and F8 (Tasnia): connects the ♡ buttons, the Saved page and the trending list to the app. */
import { $ } from './shared.js';
import { currentUser } from './auth.js';
import { createBookmarks } from './bookmarks.js';
import { createTrending } from './trending.js';
import { createSavedPage } from './saved-page.js';

const getUser = () => currentUser;
const bookmarks = createBookmarks({ getUser });
const trending = createTrending({ onRendered: bookmarks.paint });
const savedPage = createSavedPage({ getUser, store: bookmarks });

let shownEvent = null; // the event that is open on the event page
let trendingIsOpen = false;
let trendingTimer;

// ==================== ♡ buttons ====================

document.addEventListener('click', (event) => {
  const button = event.target.closest('[data-bookmark]');
  if (!button) return;
  event.preventDefault();
  if (currentUser) bookmarks.toggle(button.dataset.bookmark);
  else location.hash = 'login';
});

// ==================== The two buttons on the event page ====================

const bookmarkButton = $('#event-bookmark');
const collectionButton = $('#event-save-collection');

/** event-detail.js sends this event after it has loaded an event. */
document.addEventListener('ayojon:eventshown', ({ detail }) => {
  shownEvent = detail.event;
  bookmarkButton.dataset.bookmark = shownEvent.id;
  bookmarkButton.dataset.title = shownEvent.title;
  collectionButton.disabled = false;
  bookmarks.paint();
});

function resetEventButtons() {
  shownEvent = null;
  delete bookmarkButton.dataset.bookmark;
  bookmarkButton.disabled = true;
  bookmarkButton.textContent = '♡ Bookmark';
  bookmarkButton.setAttribute('aria-pressed', 'false');
  collectionButton.disabled = true;
}

collectionButton.addEventListener('click', () => {
  if (currentUser) savedPage.openPicker(shownEvent);
  else location.hash = 'login';
});

// ==================== When something changes ====================

document.addEventListener('ayojon:viewchange', ({ detail }) => {
  resetEventButtons();

  trendingIsOpen = detail.view === 'events';
  if (trendingIsOpen) trending.load();
  else trending.cancel();

  if (detail.view === 'saved') savedPage.show(detail.params);
  else savedPage.leave();
});

document.addEventListener('ayojon:cardsrendered', () => bookmarks.paint());
document.addEventListener('ayojon:sessionchange', () => bookmarks.refresh());

document.addEventListener('ayojon:bookmarkschange', () => {
  savedPage.onBookmarksChange();

  // A save can change the ranking. Wait 600 ms, in case the user clicks more than one ♡.
  clearTimeout(trendingTimer);
  trendingTimer = setTimeout(() => {
    if (trendingIsOpen) trending.load({ quiet: true });
  }, 600);
});

resetEventButtons();
