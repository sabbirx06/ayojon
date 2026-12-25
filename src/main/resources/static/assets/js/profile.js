/* The Profile page (Sabbir): account details, points and badges (F3),
   check-in history (attendance.js) and claimed vouchers (vouchers.js).
   The heat map and the dashboard on the same page are loaded by insights-wiring.js. */
import { $, api, escapeHtml } from './shared.js';
import { currentUser } from './auth.js';
import { createAttendance } from './attendance.js';
import { showVoucherRewards } from './vouchers.js';

const attendance = createAttendance($('#profile-attendance'), { getUser: () => currentUser });
const badgeGrid = $('#profile-badges-grid');
const badgeStatus = $('#profile-badges-status');

let profileIsOpen = false;

// Goes up by one on every load, so a late answer can be ignored.
let loadNumber = 0;

// ==================== When to load ====================

document.addEventListener('ayojon:viewchange', (event) => {
  profileIsOpen = event.detail.view === 'profile';
  if (profileIsOpen) {
    openProfile();
  } else {
    closeProfile();
  }
});

// The user logged in or out.
document.addEventListener('ayojon:sessionchange', () => {
  showAccount();
  attendance.clear();
  if (profileIsOpen) openProfile();
});

document.addEventListener('ayojon:voucherclaimed', () => {
  if (profileIsOpen) showVoucherRewards(currentUser);
});

function openProfile() {
  showAccount();
  attendance.activate();
  loadPointsAndBadges();
  showVoucherRewards(currentUser);
}

function closeProfile() {
  loadNumber++;
  attendance.clear();
  showVoucherRewards(null);
}

// ==================== Account details ====================

function showAccount() {
  if (currentUser) {
    $('#profile-name').textContent = currentUser.name;
    $('#profile-email').textContent = currentUser.email;
    $('#profile-avatar').textContent = currentUser.name.slice(0, 1).toUpperCase();
    showPoints(currentUser.points);
  } else {
    $('#profile-name').textContent = 'Your profile';
    $('#profile-email').textContent = 'Log in to see your account details.';
    $('#profile-avatar').textContent = 'A';
    $('#profile-points').textContent = '—';
  }
  $('#profile-login').hidden = Boolean(currentUser);
}

function showPoints(points) {
  $('#profile-points').textContent = Number(points || 0).toLocaleString('en-BD');
}

// ==================== Points and badges (F3) ====================

async function loadPointsAndBadges() {
  loadNumber++;
  const myLoad = loadNumber;
  const user = currentUser;

  badgeGrid.replaceChildren();
  if (!user) {
    badgeStatus.textContent = 'Log in to see your badges.';
    return;
  }
  badgeStatus.textContent = 'Loading badges…';

  // allSettled waits for both answers, even if one of them fails.
  const [session, badges] = await Promise.allSettled([
    api('/api/auth/me'), // the newest points
    api('/api/attendance/badges/me'),
  ]);
  if (myLoad !== loadNumber || currentUser !== user) return;

  const newestUser = session.value?.user;
  if (newestUser?.id === user.id) showPoints(newestUser.points);

  if (badges.status === 'rejected') {
    badgeStatus.textContent = 'Could not load your badges.';
    return;
  }
  badgeStatus.textContent = badges.value.length === 0 ? 'No badges earned yet.' : '';
  badgeGrid.innerHTML = badgeCards(badges.value);
}

function badgeCards(badges) {
  let html = '';
  for (const badge of badges) {
    html += `
      <article class="card badge-card">
        <h3>${escapeHtml(badge.name)}</h3>
        <p>${escapeHtml(badge.description)}</p>
      </article>`;
  }
  return html;
}
