/* F12 (Nawshin): the notifications window, with two tabs:
     Alerts      messages about events that changed
     Following   the events you follow
   New messages arrive by themselves through a live connection to the server (an EventSource). */
import { $, escapeHtml, toast, api } from './shared.js';
import { currentUser } from './auth.js';

let notifications = []; // newest first
let liveConnection = null;

// ==================== Alerts ====================

async function loadNotifications() {
  if (!currentUser) return;
  try {
    notifications = await api('/api/notifications');
    showNotifications();
  } catch {
    // They are loaded again when the user opens the window.
  }
}

function showNotifications() {
  const unreadCount = notifications.filter((item) => !item.read).length;
  $('#unread-count').textContent = unreadCount;
  $('#unread-count').classList.toggle('has-unread', unreadCount > 0);
  $('#mark-all-notifications-read').hidden = unreadCount === 0;
  $('#notifications-alerts-tab').textContent =
    unreadCount > 0 ? `Alerts (${unreadCount})` : 'Alerts';

  const list = $('#notification-list');
  if (notifications.length === 0) {
    list.className = 'empty-state';
    list.innerHTML = `
      <span aria-hidden="true">♧</span>
      <p>No notifications yet. Follow events to receive real-time alerts whenever time, venue, or status details change.</p>`;
    return;
  }
  list.className = 'notification-items';
  list.innerHTML = notifications.map(notificationHtml).join('');
}

function notificationHtml(item) {
  let link = '<span></span>';
  if (item.eventId) {
    link = `<a class="text-link" style="min-height:28px;" href="#event-detail?id=${item.eventId}" data-close-dialog>View event ↗</a>`;
  }

  let readButton = `<button type="button" class="btn btn-sm btn-outline" data-mark-read="${item.id}">Mark read</button>`;
  if (item.read) readButton = '<span class="muted small">Read</span>';

  return `
    <article class="notification-item ${item.read ? '' : 'unread'}" data-notification-id="${item.id}">
      <div class="notification-item-header">
        <strong>${escapeHtml(item.eventTitle || 'Event update')}</strong>
        <span class="muted small">${escapeHtml(dhakaTime(item.createdAt))}</span>
      </div>
      <p class="notification-message">${escapeHtml(item.message)}</p>
      <div class="notification-actions">${link}${readButton}</div>
    </article>`;
}

/** The database stores these times in UTC, without saying so. "Z" at the end means UTC. */
function dhakaTime(utcTime) {
  if (!utcTime) return '';
  const text = new Date(`${utcTime}Z`).toLocaleString('en-GB', {
    timeZone: 'Asia/Dhaka',
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
  return `${text} BDT`;
}

async function markRead(button) {
  const id = Number(button.dataset.markRead);
  button.disabled = true;
  try {
    await api(`/api/notifications/${id}/read`, { method: 'POST' });
    notifications.find((item) => item.id === id).read = true;
    showNotifications();
  } catch (error) {
    button.disabled = false;
    toast(error.message || 'Could not mark notification as read.');
  }
}

async function markAllRead() {
  const button = $('#mark-all-notifications-read');
  button.disabled = true;
  try {
    await api('/api/notifications/read-all', { method: 'POST' });
    for (const item of notifications) item.read = true;
    showNotifications();
  } catch (error) {
    toast(error.message || 'Could not mark notifications as read.');
  } finally {
    button.disabled = false;
  }
}

// ==================== Following ====================

async function loadFollowedEvents() {
  if (!currentUser) return;
  showFollowedMessage('<p>Loading followed events…</p>');
  try {
    const events = await api('/api/events/following');
    $('#notifications-following-tab').textContent = `Following (${events.length})`;

    if (events.length === 0) {
      showFollowedMessage(
        '<p>You are not following any events yet. Open an event and click Follow Event Updates.</p>',
      );
      return;
    }
    $('#followed-events-list').className = 'followed-items';
    $('#followed-events-list').innerHTML = events.map(followedEventHtml).join('');
  } catch (error) {
    const message = error.message || 'Could not load followed events.';
    showFollowedMessage(`<p class="form-error">${escapeHtml(message)}</p>`);
  }
}

function showFollowedMessage(html) {
  $('#followed-events-list').className = 'empty-state';
  $('#followed-events-list').innerHTML = html;
}

function followedEventHtml(event) {
  let verified = '';
  if (event.verified) {
    verified = '<span class="trust-badge" style="margin-left:6px;">✧ Verified</span>';
  }

  let link = '<span class="muted small">No longer publicly active</span>';
  if (event.status === 'PUBLISHED') {
    link = `<a class="text-link" style="min-height:28px;" href="#event-detail?id=${event.eventId}" data-close-dialog>Open event ↗</a>`;
  }

  return `
    <article class="followed-item" data-followed-id="${event.eventId}">
      <div class="followed-item-header">
        <div><strong>${escapeHtml(event.title)}</strong>${verified}</div>
        <span class="badge">${escapeHtml(event.status)}</span>
      </div>
      <p class="muted small" style="margin:0;">⌖ ${escapeHtml(event.venueName)}, ${escapeHtml(event.area)} · ${escapeHtml(event.category)}</p>
      <div class="notification-actions">
        ${link}
        <button type="button" class="btn btn-sm btn-outline" data-unfollow-id="${event.eventId}">Unfollow</button>
      </div>
    </article>`;
}

async function unfollow(button) {
  const eventId = Number(button.dataset.unfollowId);
  button.disabled = true;
  try {
    await api(`/api/events/${eventId}/follow`, { method: 'DELETE' });
    toast('Unfollowed event.');
    // The listener at the end of this file loads the list again.
    document.dispatchEvent(
      new CustomEvent('ayojon:followchange', { detail: { eventId, following: false } }),
    );
  } catch (error) {
    button.disabled = false;
    toast(error.message || 'Could not unfollow event.');
  }
}

// ==================== Live connection ====================

function connect() {
  disconnect();
  if (typeof EventSource !== 'function') return; // a very old browser

  liveConnection = new EventSource('/api/notifications/stream');
  liveConnection.onopen = () => showLiveStatus('● Live real-time notifications active');
  liveConnection.onerror = () => showLiveStatus('Reconnecting live stream…'); // it retries by itself
  liveConnection.addEventListener('notification', (message) => {
    receiveNotification(JSON.parse(message.data));
  });
}

function receiveNotification(notification) {
  const isKnown = notifications.some((item) => item.id === notification.id);
  if (!isKnown) notifications.unshift(notification); // add it at the top
  showNotifications();
  toast(notification.message);
  document.dispatchEvent(new CustomEvent('ayojon:notification', { detail: notification }));
}

function disconnect() {
  if (liveConnection) liveConnection.close();
  liveConnection = null;
  showLiveStatus('Live updates disconnected');
}

function showLiveStatus(text) {
  $('#notifications-live-status').textContent = text;
}

// ==================== Start ====================

/** Runs after every login and logout. */
function sessionChanged() {
  if (currentUser) {
    loadNotifications();
    connect();
  } else {
    disconnect();
    notifications = [];
    showNotifications();
  }
}

export function initNotifications() {
  document.addEventListener('ayojon:sessionchange', sessionChanged);

  document.addEventListener('click', (event) => {
    if (event.target.closest('[data-dialog="notifications-modal"]')) {
      loadNotifications();
      loadFollowedEvents();
    }
  });

  $('#notification-list').addEventListener('click', (event) => {
    const button = event.target.closest('[data-mark-read]');
    if (button) markRead(button);
  });
  $('#followed-events-list').addEventListener('click', (event) => {
    const button = event.target.closest('[data-unfollow-id]');
    if (button) unfollow(button);
  });
  $('#mark-all-notifications-read').addEventListener('click', markAllRead);
  $('#notifications-following-tab').addEventListener('click', loadFollowedEvents);

  document.addEventListener('ayojon:followchange', () => {
    if ($('#notifications-modal').open) loadFollowedEvents();
  });

  sessionChanged();
}
