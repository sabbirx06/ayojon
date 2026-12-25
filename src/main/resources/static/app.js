/* The start of the page. It loads every feature file and handles the shared things:
   which view is open, the menu, roles, tabs and pop-up windows.

   The whole site is one HTML page. Each "page" is a <section> in index.html, and the part of the
   address after # says which one is visible, for example #discover or #event-detail?id=3. */
import { $, $$, toast } from './assets/js/shared.js';
import { currentUser, sessionLoading, initAuth } from './assets/js/auth.js';
import './assets/js/profile.js';
import './assets/js/leaderboard.js';
import './assets/js/discover.js';
import './assets/js/insights-wiring.js';
import './assets/js/event-detail.js';
import './assets/js/saved.js';
import './assets/js/calendar-export.js';
import './assets/js/disputes.js';
import { initOrganizerView } from './assets/js/organizer.js';
import { initAdminView } from './assets/js/admin.js';
import { initNotifications } from './assets/js/notifications.js';
import { initPlannerView } from './assets/js/planner.js';

let activeView = '';
let eventsScroll = 0; // how far the Events page was scrolled, so Back returns to the same place

// ==================== Dark and green theme ====================

$('#theme-toggle').addEventListener('click', () => {
  const forest = document.documentElement.dataset.theme !== 'forest';
  document.documentElement.dataset.theme = forest ? 'forest' : 'slate';
  $('#theme-toggle').setAttribute('aria-pressed', String(forest));
  $('#theme-toggle').title = forest ? 'Switch to charcoal and blue' : 'Switch to green and gold';
  $('meta[name="theme-color"]').content = forest ? '#071510' : '#09090b';
});

// ==================== Roles ====================

// This only hides links on the page. The real check is on the server, in SecurityConfig.java.

/** The role chosen in the preview menu, or else the real role of the account. */
function effectiveRole() {
  if (!currentUser) return 'USER';
  return $('#demo-role').value || currentUser.role;
}

function canView(view) {
  if (view === 'landing' || view === 'auth') return true;
  if (!currentUser) return false;
  const role = effectiveRole();
  if (view === 'admin') return role === 'ADMIN';
  if (view === 'organizer') return role === 'ORGANIZER';
  return true;
}

function updateRoles() {
  if (!currentUser) closeMenu();
  document.documentElement.dataset.userRole = currentUser ? currentUser.role : '';
  document.documentElement.dataset.previewRole = effectiveRole();

  for (const element of $$('[data-session-only]')) element.hidden = !currentUser;
  for (const element of $$('[data-guest-only]')) element.hidden = Boolean(currentUser);
  for (const link of $$('[data-role]')) link.hidden = !canView(link.dataset.nav);
  for (const link of $$('.brand')) link.href = currentUser ? '#discover' : '#landing';

  const selector = $('#demo-role');
  selector.closest('.role-switcher').hidden = !currentUser;
  selector.disabled = !currentUser;
  if (!currentUser) selector.value = '';
}

$('#demo-role').addEventListener('change', () => {
  updateRoles();
  document.dispatchEvent(new CustomEvent('ayojon:sessionchange'));
  if (!currentUser) return;
  if (!canView(activeView)) location.hash = 'discover';
  toast(
    $('#demo-role').value
      ? 'Preview role updated. Your account permissions are unchanged.'
      : 'Showing your account role.',
  );
});

// ==================== Which view is open ====================

// Old names that still work, so old links do not break.
const aliases = {
  home: 'landing',
  explore: 'events',
  plans: 'planner',
  'my-events': 'profile',
  rewards: 'profile',
  'how-it-works': 'landing',
  organizers: 'organizer',
};

// Every view and its title. A view called X is the section with id "X-view" in index.html.
const viewTitles = {
  landing: 'Find your next event',
  discover: 'Discover',
  events: 'Events',
  'event-detail': 'Event details',
  saved: 'Saved',
  planner: 'Planner',
  leaderboard: 'Leaderboard',
  profile: 'Profile',
  organizer: 'Organizer Hub',
  admin: 'Admin Panel',
  auth: 'Your account',
};

/** Reads the address: "#event-detail?id=3" gives the name "event-detail" and the parameter id=3. */
function readRoute() {
  const [hashName = '', query = ''] = location.hash.slice(1).split('?');
  const name = hashName.replace(/-view$/, '');
  return { name: aliases[name] || name, params: new URLSearchParams(query) };
}

function chooseView(name) {
  if (name === 'login' || name === 'signup') return 'auth'; // both use the same form
  if (viewTitles[name]) return name;
  return currentUser ? 'discover' : 'landing'; // an empty or unknown address
}

/** Runs every time the address changes. */
function route() {
  const { name, params } = readRoute();
  const view = chooseView(name);

  if (currentUser && (view === 'landing' || view === 'auth')) {
    location.replace('#discover');
    return;
  }
  if (!canView(view)) {
    if (sessionLoading) return; // we do not know yet who is logged in
    if (currentUser) toast('Choose the matching preview role to open this workspace.');
    location.replace(currentUser ? '#discover' : '#signup');
    return;
  }

  const previousView = activeView;
  if (previousView === 'events') eventsScroll = window.scrollY;
  activeView = view;

  for (const panel of $$('.view-panel')) panel.hidden = panel.id !== `${view}-view`;
  for (const dialog of $$('dialog[open]')) dialog.close();
  markActiveLink(view);
  closeMenu();
  document.title = `${viewTitles[view]} | Ayojon`;

  // Tells every feature file that another view is open, so it can load its data.
  document.dispatchEvent(new CustomEvent('ayojon:viewchange', { detail: { name, view, params } }));

  scrollToStart(view, previousView, params);
  $('#main').focus({ preventScroll: true }); // screen readers start reading the new view
}

function markActiveLink(view) {
  const linkName = view === 'event-detail' ? 'events' : view;
  for (const link of $$('[data-nav]')) {
    const isActive = link.dataset.nav === linkName;
    link.classList.toggle('active', isActive);
    if (isActive) link.setAttribute('aria-current', 'page');
    else link.removeAttribute('aria-current');
  }
}

function scrollToStart(view, previousView, params) {
  const isBackToEvents = view === 'events' && previousView === 'event-detail';
  window.scrollTo({ top: isBackToEvents ? eventsScroll : 0, behavior: 'instant' });

  const section = params.get('section');
  if (view === 'landing' && (section === 'how-it-works' || section === 'for-organizers')) {
    document.getElementById(section).scrollIntoView();
  }
}

// ==================== Menu on phones ====================

function closeMenu() {
  $('#primary-nav').classList.remove('open');
  $('.menu-toggle').setAttribute('aria-expanded', 'false');
  $('.menu-toggle').setAttribute('aria-label', 'Open navigation');
}

$('.menu-toggle').addEventListener('click', () => {
  const open = $('#primary-nav').classList.toggle('open');
  $('.menu-toggle').setAttribute('aria-expanded', String(open));
  $('.menu-toggle').setAttribute('aria-label', open ? 'Close navigation' : 'Open navigation');
});
$('#primary-nav').addEventListener('click', (event) => {
  if (event.target.closest('a')) closeMenu();
});
document.addEventListener('keydown', (event) => {
  if (event.key === 'Escape' && $('#primary-nav').classList.contains('open')) {
    closeMenu();
    $('.menu-toggle').focus();
  }
});

// ==================== Tabs ====================

/** Shows one tab and hides the others in the same list. */
function selectTab(chosenTab) {
  const list = chosenTab.closest('[role=tablist]');
  for (const tab of list.querySelectorAll('[role=tab]')) {
    const isChosen = tab === chosenTab;
    tab.setAttribute('aria-selected', String(isChosen));
    tab.tabIndex = isChosen ? 0 : -1;
    document.getElementById(tab.getAttribute('aria-controls')).hidden = !isChosen;
  }
}

/** The arrow keys, Home and End move between tabs. */
function moveWithKeyboard(event) {
  const tabs = [...event.currentTarget.querySelectorAll('[role=tab]')];
  const current = tabs.indexOf(document.activeElement);
  if (current < 0) return;

  let next;
  if (event.key === 'ArrowRight') next = (current + 1) % tabs.length;
  else if (event.key === 'ArrowLeft') next = (current - 1 + tabs.length) % tabs.length;
  else if (event.key === 'Home') next = 0;
  else if (event.key === 'End') next = tabs.length - 1;
  else return;

  event.preventDefault();
  selectTab(tabs[next]);
  tabs[next].focus();
}

for (const list of $$('[role=tablist]')) {
  list.addEventListener('keydown', moveWithKeyboard);
  list.addEventListener('click', (event) => {
    const tab = event.target.closest('[role=tab]');
    if (tab) selectTab(tab);
  });
}

// ==================== Pop-up windows ====================

// In index.html: data-dialog="some-id" opens a <dialog>, data-close-dialog closes it.
document.addEventListener('click', (event) => {
  const openButton = event.target.closest('[data-dialog]');
  if (openButton) document.getElementById(openButton.dataset.dialog).showModal();

  const closeButton = event.target.closest('[data-close-dialog]');
  if (closeButton) closeButton.closest('dialog').close();

  if (!event.target.closest('.site-header')) closeMenu();
});

/** A click on the dark area around a window closes it. */
function closeOnOutsideClick(event) {
  const dialog = event.currentTarget;
  if (event.target !== dialog) return; // the click was on something inside the window

  const box = dialog.getBoundingClientRect();
  const isInside =
    event.clientX >= box.left &&
    event.clientX <= box.right &&
    event.clientY >= box.top &&
    event.clientY <= box.bottom;
  if (!isInside) dialog.close();
}

for (const dialog of $$('dialog')) dialog.addEventListener('click', closeOnOutsideClick);

// ==================== Start ====================

document.addEventListener('ayojon:sessionchange', updateRoles);
document.addEventListener('ayojon:sessionready', () => {
  if (activeView !== 'auth' || currentUser) route();
});
$('#year').textContent = new Date().getFullYear();
window.addEventListener('hashchange', route);

updateRoles();
route();
initAuth();
initNotifications();
initPlannerView();
initOrganizerView();
initAdminView();
