import { $, escapeHtml, toast, api } from './shared.js';
import { currentUser } from './auth.js';

let eventSource = null;
let notifications = [];
let initialized = false;

function formatUtcTimestamp(raw) {
  if (!raw) return '';
  const hasZone = /[zZ]$|[+-]\d{2}:?\d{2}$/.test(raw);
  const date = new Date(hasZone ? raw : `${raw}Z`);
  if (Number.isNaN(date.getTime())) return '';
  return `${date.toLocaleString('en-GB', {
    timeZone: 'Asia/Dhaka',
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false
  })} BDT`;
}

function updateUnreadBadge(count) {
  const badge = $('#unread-count');
  if (badge) {
    badge.textContent = String(count);
    badge.classList.toggle('has-unread', count > 0);
  }
  const markAllBtn = $('#mark-all-notifications-read');
  if (markAllBtn) {
    markAllBtn.hidden = count <= 0;
  }
}

function renderNotifications() {
  const container = $('#notification-list');
  if (!container) return;

  const unread = notifications.filter(n => !n.read).length;
  updateUnreadBadge(unread);

  const alertsTab = $('#notifications-alerts-tab');
  if (alertsTab) {
    alertsTab.textContent = unread > 0 ? `Alerts (${unread})` : 'Alerts';
  }

  if (!notifications.length) {
    container.className = 'empty-state';
    container.innerHTML = `
      <span aria-hidden="true">♧</span>
      <p>No notifications yet. Follow events to receive real-time alerts whenever time, venue, or status details change.</p>`;
    return;
  }

  container.className = 'notification-items';
  container.innerHTML = notifications.map(n => `
    <article class="notification-item${n.read ? '' : ' unread'}" data-notification-id="${n.id}">
      <div class="notification-item-header">
        <strong>${escapeHtml(n.eventTitle || 'Event update')}</strong>
        <span class="muted small">${escapeHtml(formatUtcTimestamp(n.createdAt))}</span>
      </div>
      <p class="notification-message">${escapeHtml(n.message)}</p>
      <div class="notification-actions">
        ${n.eventId ? `<a class="text-link" style="min-height:28px;" href="#event-detail?id=${n.eventId}" data-close-dialog>View event ↗</a>` : '<span></span>'}
        ${n.read ? '<span class="muted small">Read</span>' : `<button type="button" class="btn btn-sm btn-outline" data-mark-read="${n.id}">Mark read</button>`}
      </div>
    </article>`).join('');

  container.querySelectorAll('[data-mark-read]').forEach(btn => {
    btn.addEventListener('click', async () => {
      const id = Number(btn.dataset.markRead);
      btn.disabled = true;
      try {
        await api(`/api/notifications/${id}/read`, { method: 'POST' });
        notifications = notifications.map(item => item.id === id ? { ...item, read: true } : item);
        renderNotifications();
      } catch (err) {
        btn.disabled = false;
        toast(err.message || 'Could not mark notification as read.');
      }
    });
  });
}

async function loadNotifications() {
  if (!currentUser) return;
  try {
    const list = await api('/api/notifications');
    if (Array.isArray(list)) {
      notifications = list;
      renderNotifications();
    }
  } catch {
    // Stream or retry on modal open will recover
  }
}

async function loadFollowedEvents() {
  const container = $('#followed-events-list');
  if (!container || !currentUser) return;
  container.className = 'empty-state';
  container.innerHTML = '<p>Loading followed events…</p>';
  try {
    const list = await api('/api/events/following');
    const tab = $('#notifications-following-tab');
    if (tab) tab.textContent = `Following (${list.length})`;

    if (!list.length) {
      container.className = 'empty-state';
      container.innerHTML = '<p>You are not following any events yet. Open an event and click Follow Event Updates.</p>';
      return;
    }

    container.className = 'followed-items';
    container.innerHTML = list.map(ev => `
      <article class="followed-item" data-followed-id="${ev.eventId}">
        <div class="followed-item-header">
          <div>
            <strong>${escapeHtml(ev.title)}</strong>
            ${ev.verified ? '<span class="trust-badge" style="margin-left:6px;">✧ Verified</span>' : ''}
          </div>
          <span class="badge">${escapeHtml(ev.status)}</span>
        </div>
        <p class="muted small" style="margin:0;">⌖ ${escapeHtml(ev.venueName)}, ${escapeHtml(ev.area)} · ${escapeHtml(ev.category)}</p>
        <div class="notification-actions">
          ${ev.status === 'PUBLISHED'
            ? `<a class="text-link" style="min-height:28px;" href="#event-detail?id=${ev.eventId}" data-close-dialog>Open event ↗</a>`
            : '<span class="muted small">No longer publicly active</span>'}
          <button type="button" class="btn btn-sm btn-outline" data-unfollow-id="${ev.eventId}">Unfollow</button>
        </div>
      </article>`).join('');

    container.querySelectorAll('[data-unfollow-id]').forEach(btn => {
      btn.addEventListener('click', async () => {
        const eventId = Number(btn.dataset.unfollowId);
        btn.disabled = true;
        try {
          await api(`/api/events/${eventId}/follow`, { method: 'DELETE' });
          toast('Unfollowed event.');
          await loadFollowedEvents();
          document.dispatchEvent(new CustomEvent('ayojon:followchange', { detail: { eventId, following: false } }));
        } catch (err) {
          btn.disabled = false;
          toast(err.message || 'Could not unfollow event.');
        }
      });
    });
  } catch (err) {
    container.className = 'empty-state';
    container.innerHTML = `<p class="form-error">${escapeHtml(err.message || 'Could not load followed events.')}</p>`;
  }
}

function setLiveStatus(text) {
  const el = $('#notifications-live-status');
  if (el) el.textContent = text;
}

function disconnectStream() {
  if (eventSource) {
    eventSource.close();
    eventSource = null;
  }
  setLiveStatus('Live updates disconnected');
}

function connectStream(EventSourceCtor = globalThis.EventSource) {
  disconnectStream();
  if (!currentUser || typeof EventSourceCtor !== 'function') return;

  const source = new EventSourceCtor('/api/notifications/stream');
  eventSource = source;

  source.addEventListener('connected', event => {
    setLiveStatus('● Live real-time notifications active');
    try {
      const data = JSON.parse(event.data || '{}');
      if (typeof data.unreadCount === 'number' && !notifications.length) {
        updateUnreadBadge(data.unreadCount);
      }
    } catch {
      // Ignore malformed payload
    }
  });

  source.addEventListener('notification', event => {
    try {
      const notif = JSON.parse(event.data);
      if (!notif || !notif.id) return;
      if (!notifications.some(existing => existing.id === notif.id)) {
        notifications = [notif, ...notifications];
      }
      renderNotifications();
      toast(notif.message || 'A followed event was updated.');
      document.dispatchEvent(new CustomEvent('ayojon:notification', { detail: notif }));
    } catch {
      // Ignore malformed SSE event
    }
  });

  source.onopen = () => setLiveStatus('● Live real-time notifications active');
  source.onerror = () => {
    if (eventSource === source) {
      setLiveStatus('Reconnecting live stream…');
    }
  };
}

function syncSession() {
  if (currentUser) {
    loadNotifications();
    connectStream();
  } else {
    disconnectStream();
    notifications = [];
    renderNotifications();
  }
}

export function initNotifications() {
  if (initialized) return;
  initialized = true;

  document.addEventListener('ayojon:sessionchange', syncSession);

  document.addEventListener('click', event => {
    if (event.target.closest('[data-dialog="notifications-modal"]')) {
      loadNotifications();
      loadFollowedEvents();
    }
  });

  $('#notifications-following-tab')?.addEventListener('click', loadFollowedEvents);

  $('#mark-all-notifications-read')?.addEventListener('click', async () => {
    const btn = $('#mark-all-notifications-read');
    if (btn) btn.disabled = true;
    try {
      await api('/api/notifications/read-all', { method: 'POST' });
      notifications = notifications.map(n => ({ ...n, read: true }));
      renderNotifications();
    } catch (err) {
      toast(err.message || 'Could not mark notifications as read.');
    } finally {
      if (btn) btn.disabled = false;
    }
  });

  document.addEventListener('ayojon:followchange', () => {
    const modal = $('#notifications-modal');
    if (modal?.open) loadFollowedEvents();
  });

  syncSession();
}
