/* F18 (Nawshin): the Admin Panel. It has four tables (pending events, all events, users, disputes)
   and the pop-up where an admin approves, rejects or edits an event.
   Hiding things here is only for looks: the server checks the ADMIN role on every /api/admin request. */
import { $, escapeHtml, toast, api } from './shared.js';
import { currentUser } from './auth.js';
import { safeUrl } from './event-format.js';

const JSON_HEADERS = { 'Content-Type': 'application/json' };

let openEvent = null; // the event shown in the pop-up
let chosenDecision = null; // 'REVISION_REQUESTED' or 'REJECTED' while the admin writes a note

function isAdmin() {
  if (!currentUser) return false;
  const role = $('#demo-role').value || currentUser.role;
  return role === 'ADMIN';
}

// ==================== The numbers at the top ====================

export async function loadDashboardStats() {
  if (!isAdmin()) return;
  try {
    const stats = await api('/api/admin/stats');
    $('#stat-pending-approvals').textContent = stats.pendingApprovals;
    $('#stat-total-events').textContent = stats.totalEvents;
    $('#stat-total-users').textContent = stats.totalUsers;
    $('#stat-open-disputes').textContent = stats.pendingDisputes;
  } catch {
    // The tables below show their own error messages.
  }
}

// ==================== The four tables ====================

/**
 * All four tables load in the same way, so they share this function.
 * makeRow turns one item from the server into the HTML of one table row.
 */
async function loadTable({ url, body, columns, tab, tabName, loading, empty, error, makeRow }) {
  const tableBody = $(body);

  function showMessage(message, extraClass = '') {
    tableBody.innerHTML = `
      <tr><td colspan="${columns}" class="table-empty ${extraClass}">${escapeHtml(message)}</td></tr>`;
  }

  if (!isAdmin()) {
    showMessage('Admin access required.');
    return [];
  }

  showMessage(loading);
  try {
    const items = await api(url);
    $(tab).textContent = `${tabName} (${items.length})`;
    if (items.length === 0) {
      showMessage(empty);
    } else {
      tableBody.innerHTML = items.map(makeRow).join('');
    }
    return items;
  } catch (problem) {
    showMessage(`${error}: ${problem.message}`, 'form-error');
    return [];
  }
}

export async function loadPendingApprovals() {
  const events = await loadTable({
    url: '/api/admin/events/pending',
    body: '#pending-approval-rows',
    columns: 4,
    tab: '#approvals-tab',
    tabName: 'Pending Event Approvals',
    loading: 'Loading pending event submissions...',
    empty: 'No pending event submissions to review. All caught up!',
    error: 'Could not load pending events',
    makeRow: pendingRow,
  });
  connectReviewButtons('#pending-approval-rows', events);
}

export async function loadAllOrganizerEvents() {
  const events = await loadTable({
    url: '/api/admin/events',
    body: '#all-events-rows',
    columns: 4,
    tab: '#all-events-tab',
    tabName: 'All Organizer Events',
    loading: 'Loading all organizer events...',
    empty: 'No events found across organizers.',
    error: 'Could not load all events',
    makeRow: eventRow,
  });
  connectReviewButtons('#all-events-rows', events);
}

export async function loadUsers() {
  await loadTable({
    url: '/api/admin/users',
    body: '#admin-user-rows',
    columns: 4,
    tab: '#users-tab',
    tabName: 'Users & Roles',
    loading: 'Loading user accounts...',
    empty: 'No users found.',
    error: 'Could not load users',
    makeRow: userRow,
  });
}

export async function loadDisputes() {
  await loadTable({
    url: '/api/admin/disputes',
    body: '#dispute-report-rows',
    columns: 5,
    tab: '#disputes-tab',
    tabName: 'Dispute Reports',
    loading: 'Loading dispute reports...',
    empty: 'No community disputes reported. All clear!',
    error: 'Could not load disputes',
    makeRow: disputeRow,
  });
}

/** Each review button opens the pop-up for the event in its row. */
function connectReviewButtons(body, events) {
  for (const button of $(body).querySelectorAll('[data-review-id]')) {
    const event = events.find((item) => item.eventId === Number(button.dataset.reviewId));
    button.addEventListener('click', () => openReviewModal(event));
  }
}

// ==================== One row of each table ====================

function badge(style, text) {
  return `<span class="status-badge status-${style}">${escapeHtml(text)}</span>`;
}

/** The server marks a revision request by starting the note with [REVISION]. */
function isWaitingForRevision(event) {
  return Boolean(event.latestNote && event.latestNote.startsWith('[REVISION]'));
}

function eventButtons(event, label, style) {
  return `
    <div class="action-buttons-row" style="margin:0;">
      <button type="button" class="btn btn-sm ${style}" data-review-id="${event.eventId}">${label}</button>
      <a class="btn btn-sm btn-outline" href="#event-detail?id=${event.eventId}">Event Page ↗</a>
    </div>`;
}

function pendingRow(event) {
  let status = badge('pending', '⏳ New');
  if (event.latestDecision === 'RESUBMITTED') {
    status = badge('resubmitted', '⟳ Resubmitted');
  } else if (isWaitingForRevision(event)) {
    status = badge('revision', '⚠ Awaiting Revision');
  }

  return `
    <tr data-event-row="${event.eventId}">
      <td>
        <div class="table-event-cell">
          <strong>${escapeHtml(event.title)}</strong>
          <small class="muted">${escapeHtml(event.categoryName)} · ⌖ ${escapeHtml(event.venueName)}</small>
          <div style="margin-top:4px;">${status}</div>
        </div>
      </td>
      <td>${escapeHtml(event.organizerName || 'Organizer')}</td>
      <td>${formatDate(event.createdAt)}</td>
      <td>${eventButtons(event, 'Review ↗', 'btn-primary')}</td>
    </tr>`;
}

function eventRow(event) {
  let status = badge('pending', '⏳ Pending Review');
  if (event.status === 'PUBLISHED') {
    status = badge('approved', '✓ Published');
  } else if (event.status === 'CANCELLED') {
    status = badge('rejected', '✕ Rejected');
  } else if (event.latestDecision === 'RESUBMITTED') {
    status = badge('resubmitted', '⟳ Resubmitted');
  } else if (isWaitingForRevision(event)) {
    status = badge('revision', '⚠ Revision Requested');
  }

  const verified = event.verified
    ? '<span class="trust-badge" style="margin-left:6px;">✧ Verified</span>'
    : '<span class="badge badge-unverified" style="margin-left:6px;">Not verified</span>';

  return `
    <tr>
      <td>
        <div class="table-event-cell">
          <strong>${escapeHtml(event.title)} ${verified}</strong>
          <small class="muted">${escapeHtml(event.categoryName)} · ⌖ ${escapeHtml(event.venueName)}</small>
        </div>
      </td>
      <td>${escapeHtml(event.organizerName || 'Organizer')}</td>
      <td>${status}</td>
      <td>${eventButtons(event, 'Details ↗', 'btn-outline')}</td>
    </tr>`;
}

function userRow(user) {
  let role = badge('pending', 'ATTENDEE');
  if (user.role === 'ADMIN') role = badge('approved', 'ADMIN');
  if (user.role === 'ORGANIZER') role = badge('resubmitted', 'ORGANIZER');

  return `
    <tr>
      <td><strong>${escapeHtml(user.name)}</strong></td>
      <td>${escapeHtml(user.email)}</td>
      <td>${role}</td>
      <td>${user.points || 0} pts</td>
    </tr>`;
}

function disputeRow(dispute) {
  let status = badge('pending', `⏳ ${dispute.status}`);
  if (dispute.status === 'RESOLVED') status = badge('approved', '✓ Resolved');
  if (dispute.status === 'DISMISSED') status = badge('rejected', 'Dismissed');

  let buttons = `
    <div class="action-buttons-row" style="margin:0;">
      <button type="button" class="btn btn-sm btn-primary" data-dispute-id="${dispute.reportId}" data-new-status="RESOLVED">Resolve</button>
      <button type="button" class="btn btn-sm btn-outline" data-dispute-id="${dispute.reportId}" data-new-status="DISMISSED">Dismiss</button>
    </div>`;
  if (dispute.status === 'RESOLVED' || dispute.status === 'DISMISSED') {
    buttons = '<small class="muted">Archived</small>';
  }

  let details = '';
  if (dispute.details) {
    details = `<p class="muted small" style="margin:2px 0 0;">${escapeHtml(dispute.details)}</p>`;
  }

  return `
    <tr>
      <td><strong>${escapeHtml(dispute.eventTitle || `Event #${dispute.eventId}`)}</strong></td>
      <td>${escapeHtml(dispute.reporterName || `User #${dispute.reporterId}`)}</td>
      <td><strong>${escapeHtml(dispute.reason)}</strong>${details}</td>
      <td>${status}</td>
      <td>${buttons}</td>
    </tr>`;
}

async function changeDisputeStatus(button) {
  const status = button.dataset.newStatus;
  try {
    await api(`/api/admin/disputes/${button.dataset.disputeId}/status`, {
      method: 'POST',
      headers: JSON_HEADERS,
      body: JSON.stringify({ status }),
    });
    toast(`Dispute marked as ${status}.`);
    await loadDisputes();
    await loadDashboardStats();
  } catch (error) {
    toast(error.message || 'Could not update dispute status.');
  }
}

// ==================== The review pop-up ====================

export async function openReviewModal(event) {
  openEvent = event;
  showEventDetails(event);
  await showReviewHistory(event);

  // A draft can be approved or rejected. Any other event can only be edited.
  const isDraft = event.status === 'DRAFT';
  $('#modal-review-form').reset();
  hideNoteForm();
  $('#review-action-selection').hidden = !isDraft;
  $('#admin-published-actions').hidden = isDraft;
  if (!isDraft) fillEditForm(event);

  $('#admin-review-modal').showModal();
}

function showEventDetails(event) {
  const verifiedBadge = $('#modal-event-verified-badge');
  verifiedBadge.textContent = event.verified ? '✧ Verified' : 'Not verified';
  verifiedBadge.className = event.verified ? 'trust-badge' : 'badge badge-unverified';
  verifiedBadge.hidden = false;

  $('#modal-event-title').textContent = event.title || 'Untitled Event';
  $('#modal-open-event-page').href = `#event-detail?id=${event.eventId}`;
  $('#modal-event-organizer').textContent = event.organizerName || 'Unknown';
  $('#modal-event-category').textContent = event.categoryName || 'General';
  $('#modal-event-venue').textContent = event.venueName
    ? `${event.venueName} (${event.areaName || ''})`
    : 'TBD';
  $('#modal-event-schedule').textContent =
    `${formatDateTime(event.startTime)} → ${formatDateTime(event.endTime)}`;
  $('#modal-event-description').textContent = event.description || 'No description provided.';

  const ticketLink = $('#modal-event-tickets');
  const ticketUrl = safeUrl(event.ticketUrl);
  ticketLink.parentElement.hidden = !ticketUrl;
  if (ticketUrl) {
    ticketLink.href = ticketUrl;
    ticketLink.textContent = ticketUrl;
  }
}

async function showReviewHistory(event) {
  const box = $('#modal-review-history');
  box.hidden = true;
  try {
    const reviews = await api(`/api/admin/events/${event.eventId}/reviews`);
    if (reviews.length === 0) return;

    let rows = '';
    for (const review of reviews) {
      const note = (review.note || '').replace(/^\[REVISION\]\s*/, '');
      rows += `
        <li>
          <strong>${escapeHtml(review.decision)}</strong> by ${escapeHtml(review.adminName)}
          <span class="muted small">${formatDateTime(review.verifiedAt)}</span>
          ${note ? `<p class="review-history-note">${escapeHtml(note)}</p>` : ''}
        </li>`;
    }
    box.innerHTML = `<h4>Review History</h4><ul class="review-history-list">${rows}</ul>`;
    box.hidden = false;
  } catch {
    // The admin can still review the event without its history.
  }
}

function fillEditForm(event) {
  $('#admin-edit-start').value = toInputTime(event.startTime);
  $('#admin-edit-end').value = toInputTime(event.endTime);
  $('#admin-edit-venue').value = event.venueName || '';
  $('#admin-edit-area').value = event.areaName || '';
  $('#admin-edit-address').value = event.venueAddress || event.venueName || '';
  $('#admin-edit-status').value = event.status || 'PUBLISHED';
}

// ==================== Decisions ====================

async function sendDecision(decision, note, successMessage) {
  try {
    await api(`/api/admin/events/${openEvent.eventId}/review`, {
      method: 'POST',
      headers: JSON_HEADERS,
      body: JSON.stringify({ decision, note }),
    });
    toast(successMessage);
    $('#admin-review-modal').close();
    await loadDashboardStats();
    await loadPendingApprovals();
    await loadAllOrganizerEvents();
  } catch (error) {
    toast(error.message || 'Action could not be completed.');
  }
}

function approveEvent() {
  if (!openEvent) return;
  const title = openEvent.title;
  const sure = confirm(`Are you sure you want to APPROVE "${title}" and publish it?`);
  if (!sure) return;

  sendDecision(
    'APPROVED',
    'Approved by admin',
    `Event "${title}" has been approved and published!`,
  );
}

function askForRevisionNote() {
  chosenDecision = 'REVISION_REQUESTED';
  showNoteForm({
    label: 'Please specify what the organizer should revise:',
    example: 'e.g. Please provide a more descriptive event schedule and confirm the venue booking.',
    buttonText: 'Send Revision Request ↗',
    buttonStyle: 'btn btn-primary',
  });
}

function askForRejectionNote() {
  chosenDecision = 'REJECTED';
  showNoteForm({
    label: 'Reason for rejection (will be sent to organizer):',
    example: 'e.g. This event does not comply with community guidelines.',
    buttonText: 'Confirm Rejection',
    buttonStyle: 'btn btn-outline',
  });
}

function showNoteForm({ label, example, buttonText, buttonStyle }) {
  $('#review-action-selection').hidden = true;
  $('#review-note-container').hidden = false;
  $('#review-note-label').textContent = label;
  $('#review-note-input').placeholder = example;
  $('#review-note-input').required = true;

  const button = $('#btn-confirm-action');
  button.textContent = buttonText;
  button.className = buttonStyle;
  button.hidden = false;
}

function hideNoteForm() {
  chosenDecision = null;
  $('#review-note-container').hidden = true;
  $('#btn-confirm-action').hidden = true;
}

function submitNote(submitEvent) {
  submitEvent.preventDefault(); // stop the browser from reloading the page
  if (!openEvent || !chosenDecision) return;

  const note = $('#review-note-input').value.trim();
  if (!note) {
    toast('Please enter a note.');
    return;
  }

  const message =
    chosenDecision === 'REVISION_REQUESTED'
      ? 'Revision request sent to organizer.'
      : `Event "${openEvent.title}" rejected.`;
  sendDecision(chosenDecision, note, message);
}

/** Saves a new time, venue or status for an event that was already reviewed. */
async function saveEventDetails() {
  if (!openEvent) return;
  try {
    const answer = await api(`/api/admin/events/${openEvent.eventId}/details`, {
      method: 'PUT',
      headers: JSON_HEADERS,
      body: JSON.stringify({
        startTime: $('#admin-edit-start').value,
        endTime: $('#admin-edit-end').value,
        venueName: $('#admin-edit-venue').value.trim(),
        venueAddress: $('#admin-edit-address').value.trim(),
        areaName: $('#admin-edit-area').value.trim(),
        latitude: openEvent.latitude ?? 23.8103, // the centre of Dhaka if none was saved
        longitude: openEvent.longitude ?? 90.4125,
        status: $('#admin-edit-status').value,
      }),
    });
    toast(answer?.message || 'Event updated and followers notified.');
    $('#admin-review-modal').close();
    await loadAllOrganizerEvents();
    await loadDashboardStats();
  } catch (error) {
    toast(error.message || 'Could not update event details.');
  }
}

// ==================== Dates ====================

function formatDate(value) {
  if (!value) return '—';
  const options = { month: 'short', day: 'numeric', year: 'numeric' };
  return new Date(value).toLocaleDateString('en-US', options);
}

function formatDateTime(value) {
  if (!value) return 'TBD';
  return new Date(value).toLocaleString('en-US', {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
  });
}

/** Turns "2026-11-20 18:00:00" into "2026-11-20T18:00", which a date-time input needs. */
function toInputTime(value) {
  return (value || '').replace(' ', 'T').slice(0, 16);
}

// ==================== Start ====================

export function initAdminView() {
  document.addEventListener('ayojon:viewchange', (event) => {
    if (event.detail.view !== 'admin') return;
    loadDashboardStats();
    loadPendingApprovals();
    loadAllOrganizerEvents();
    loadUsers();
    loadDisputes();
  });

  $('#approvals-tab').addEventListener('click', loadPendingApprovals);
  $('#all-events-tab').addEventListener('click', loadAllOrganizerEvents);
  $('#users-tab').addEventListener('click', loadUsers);
  $('#disputes-tab').addEventListener('click', loadDisputes);

  $('#dispute-report-rows').addEventListener('click', (event) => {
    const button = event.target.closest('[data-dispute-id]');
    if (button) changeDisputeStatus(button);
  });

  $('#btn-approve-event').addEventListener('click', approveEvent);
  $('#btn-request-revision').addEventListener('click', askForRevisionNote);
  $('#btn-reject-event').addEventListener('click', askForRejectionNote);
  $('#btn-cancel-action').addEventListener('click', () => {
    hideNoteForm();
    $('#review-action-selection').hidden = false;
  });
  $('#modal-review-form').addEventListener('submit', submitNote);
  $('#btn-admin-save-details').addEventListener('click', saveEventDetails);
}
