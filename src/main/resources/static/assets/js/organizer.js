/* F16 and F17 (Nora): the Organizer Hub.
     F16: submit a new event, or edit or delete it before it is approved
     F17: change the time, venue or status of a published event, or cancel it
   The list also shows the review status of each event (F18, Nawshin). */
import { $, escapeHtml, toast, api } from './shared.js';
import { currentUser } from './auth.js';
import { safeUrl } from './event-format.js';

const JSON_HEADERS = { 'Content-Type': 'application/json' };

// These cannot change after an event is published.
const LOCKED_FIELDS = ['title', 'category', 'ticketUrl', 'posterUrl', 'description'];

let editedEvent = null; // the event being edited, or null when submitting a new one

function isOrganizer() {
  if (!currentUser) return false;
  const role = $('#demo-role').value || currentUser.role;
  return role === 'ORGANIZER';
}

// ==================== My events ====================

export async function loadOrganizerListings() {
  const box = $('#organizer-listings');

  if (!isOrganizer()) {
    box.innerHTML = `
      <div class="empty-state">
        <span aria-hidden="true">🔒</span>
        <h3>Organizer access required</h3>
        <p>Please log in with an Organizer account to view your submissions.</p>
      </div>`;
    return;
  }

  box.innerHTML = '<div class="empty-state"><p>Loading your events...</p></div>';
  try {
    const events = await api('/api/events/mine');
    const countText = events.length === 1 ? '1 listing' : `${events.length} listings`;
    $('#submitted-title').nextElementSibling.textContent = countText;
    showListings(box, events);
  } catch (error) {
    box.innerHTML = `
      <div class="empty-state">
        <p class="form-error">Could not load listings: ${escapeHtml(error.message)}</p>
        <button class="btn btn-outline" id="retry-organizer-listings">Retry</button>
      </div>`;
    $('#retry-organizer-listings').addEventListener('click', loadOrganizerListings);
  }
}

function showListings(box, events) {
  if (events.length === 0) {
    box.innerHTML = `
      <div class="empty-state">
        <span aria-hidden="true">↗</span>
        <h3>A little idea can bring people together.</h3>
        <p>You haven't submitted any events yet. Use the form on the left to submit your first gathering for review.</p>
      </div>`;
    return;
  }

  box.innerHTML = `<div class="organizer-event-cards">${events.map(eventCard).join('')}</div>`;

  for (const button of box.querySelectorAll('[data-edit-id]')) {
    const event = events.find((item) => item.eventId === Number(button.dataset.editId));
    button.addEventListener('click', () => startEdit(event));
  }
  for (const button of box.querySelectorAll('[data-delete-id]')) {
    const event = events.find((item) => item.eventId === Number(button.dataset.deleteId));
    button.addEventListener('click', () => deleteDraft(event, button));
  }
}

/** Decides which badge, admin feedback and edit button an event gets. */
export function describeStatus(event) {
  const note = event.latestNote || '';

  if (event.status === 'PUBLISHED') {
    return { style: 'approved', text: '✓ Published', editText: 'Update Time / Venue / Status ↗' };
  }
  if (event.status === 'CANCELLED') {
    return {
      style: 'rejected',
      text: '✕ Rejected',
      feedbackTitle: 'Admin feedback:',
      feedback: note,
    };
  }
  // Must come before the revision check: the admin's old note is still there after a resubmit.
  if (event.status === 'DRAFT' && event.latestDecision === 'RESUBMITTED') {
    return { style: 'resubmitted', text: '⟳ Resubmitted · Pending Review', editText: 'Edit ↗' };
  }
  if (event.status === 'DRAFT' && note.startsWith('[REVISION]')) {
    return {
      style: 'revision',
      text: '⚠ Revision Requested',
      feedbackTitle: 'Admin requested revisions:',
      feedback: note.replace('[REVISION]', '').trim(),
      editText: 'Edit & Resubmit ↗',
    };
  }
  return { style: 'pending', text: '⏳ Pending Review', editText: 'Edit ↗' };
}

function eventCard(event) {
  const status = describeStatus(event);

  const verified = event.verified
    ? '<span class="trust-badge">✧ Verified</span>'
    : '<span class="badge badge-unverified">Not verified</span>';

  let feedback = '';
  if (status.feedback) {
    feedback = `
      <div class="review-feedback-box feedback-${status.style}">
        <strong>${status.feedbackTitle}</strong>
        <p>${escapeHtml(status.feedback)}</p>
      </div>`;
  }

  let deleteButton = '';
  if (event.status === 'DRAFT') {
    deleteButton = `<button type="button" class="btn btn-sm btn-danger-outline" data-delete-id="${event.eventId}">Delete</button>`;
  }

  let editButton = '';
  if (status.editText) {
    editButton = `
      <div class="listing-card-actions">
        <button type="button" class="btn btn-sm btn-outline" data-edit-id="${event.eventId}">${status.editText}</button>
        ${deleteButton}
      </div>`;
  }

  let poster = '';
  const posterUrl = safeUrl(event.posterUrl);
  if (posterUrl) {
    poster = `<img src="${escapeHtml(posterUrl)}" alt="Event poster" loading="lazy" style="max-width:100%;border-radius:8px">`;
  }

  return `
    <article class="organizer-listing-card card">
      <div class="listing-card-header">
        <div>
          <span class="eyebrow">${escapeHtml(event.categoryName || 'Event')} · ${escapeHtml(event.areaName)}</span>
          <h3 class="listing-card-title">${escapeHtml(event.title)}</h3>
        </div>
        <div><span class="status-badge status-${status.style}">${status.text}</span> ${verified}</div>
      </div>
      <p class="muted small">⌖ ${escapeHtml(event.venueName)} · ${escapeHtml(startText(event.startTime))}</p>
      ${poster}
      ${feedback}
      ${editButton}
    </article>`;
}

function startText(startTime) {
  if (!startTime) return '';
  return new Date(startTime).toLocaleString('en-US', {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
  });
}

/** Deletes an event that is not approved yet, after asking. */
async function deleteDraft(event, button) {
  if (!confirm(`Delete "${event.title}"? This cannot be undone.`)) return;

  button.disabled = true;
  try {
    await api(`/api/events/${event.eventId}`, { method: 'DELETE' });
    if (editedEvent?.eventId === event.eventId) cancelEdit();
    toast('Event deleted.');
  } catch (error) {
    toast(error.message || 'Could not delete the event.');
  }
  await loadOrganizerListings();
}

// ==================== Edit mode ====================

/** Copies an event into the form. */
function startEdit(event) {
  editedEvent = event;
  const isLive = event.status !== 'DRAFT';
  const form = $('#event-submission-form');
  const fields = form.elements;

  fields.title.value = event.title || '';
  fields.startTime.value = toInputTime(event.startTime);
  fields.endTime.value = toInputTime(event.endTime);
  fields.venue.value = event.venueName || '';
  fields.address.value = event.venueAddress || event.venueName || '';
  fields.area.value = event.areaName || '';
  fields.category.value = event.categoryName || 'Music';
  fields.latitude.value = event.latitude ?? '';
  fields.longitude.value = event.longitude ?? '';
  fields.ticketUrl.value = event.ticketUrl || '';
  fields.posterUrl.value = event.posterUrl || '';
  fields.description.value = event.description || '';
  if (isLive) fields.status.value = event.status;

  setFieldsLocked(isLive);
  $('#organizer-status-field').hidden = !isLive;
  $('#organizer-edit-mode').hidden = false;
  $('#editing-event-name').textContent = isLive ? `${event.title} (Live Update)` : event.title;
  $('#event-submit-button').textContent = isLive
    ? 'Save Changes & Notify Followers ↗'
    : 'Resubmit for Review ↗';
  form.scrollIntoView({ behavior: 'smooth' });
}

/** Empties the form and goes back to submitting a new event. */
export function cancelEdit() {
  editedEvent = null;
  $('#event-submission-form').reset();
  setFieldsLocked(false);
  $('#organizer-status-field').hidden = true;
  $('#organizer-edit-mode').hidden = true;
  $('#event-submit-button').textContent = 'Submit for approval ↗';
}

function setFieldsLocked(locked) {
  const fields = $('#event-submission-form').elements;
  for (const name of LOCKED_FIELDS) {
    fields[name].disabled = locked;
  }
}

/** Turns "2026-11-20 18:00:00" into "2026-11-20T18:00", which a date-time input needs. */
function toInputTime(value) {
  return (value || '').replace(' ', 'T').slice(0, 16);
}

// ==================== Sending the form ====================

function readForm() {
  const fields = $('#event-submission-form').elements;
  const venueName = fields.venue.value.trim();
  return {
    title: fields.title.value.trim(),
    startTime: fields.startTime.value,
    endTime: fields.endTime.value,
    venueName,
    venueAddress: fields.address.value.trim() || venueName,
    areaName: fields.area.value.trim() || 'Dhaka',
    categoryName: fields.category.value || 'Music',
    latitude: parseFloat(fields.latitude.value),
    longitude: parseFloat(fields.longitude.value),
    ticketUrl: fields.ticketUrl.value.trim() || null,
    posterUrl: fields.posterUrl.value.trim() || null,
    description: fields.description.value.trim(),
  };
}

/** Quick checks for the user. The server checks everything again. */
function checkForm(data) {
  if (!data.title) throw new Error('Please provide an event title.');
  if (!data.startTime || !data.endTime) {
    throw new Error('Please select both start and end dates/times.');
  }
  if (!data.venueName) throw new Error('Please provide a venue name.');
  if (Number.isNaN(data.latitude) || Number.isNaN(data.longitude)) {
    throw new Error('Please enter the venue latitude and longitude.');
  }
}

async function submitForm(submitEvent) {
  submitEvent.preventDefault(); // stop the browser from reloading the page
  const button = $('#event-submit-button');
  button.disabled = true;

  try {
    const data = readForm();
    checkForm(data);

    if (!editedEvent) {
      await submitNewEvent(data);
    } else if (editedEvent.status === 'DRAFT') {
      await resubmitDraft(data);
    } else {
      await updateLiveEvent(data);
    }
    cancelEdit();
    await loadOrganizerListings();
  } catch (error) {
    toast(error.message || 'Could not submit event.');
  } finally {
    button.disabled = false;
  }
}

async function submitNewEvent(data) {
  await api('/api/events', {
    method: 'POST',
    headers: JSON_HEADERS,
    body: JSON.stringify(data),
  });
  toast('Event submitted successfully for review!');
}

async function resubmitDraft(data) {
  await api(`/api/events/${editedEvent.eventId}`, {
    method: 'PUT',
    headers: JSON_HEADERS,
    body: JSON.stringify(data),
  });
  toast('Event updated and resubmitted for admin review!');
}

async function updateLiveEvent(data) {
  await api(`/api/events/${editedEvent.eventId}/details`, {
    method: 'PUT',
    headers: JSON_HEADERS,
    body: JSON.stringify({
      startTime: data.startTime,
      endTime: data.endTime,
      venueName: data.venueName,
      venueAddress: data.venueAddress,
      areaName: data.areaName,
      latitude: data.latitude,
      longitude: data.longitude,
      status: $('#event-submission-form').elements.status.value || editedEvent.status,
    }),
  });
  toast('Event updated and followers notified of any changes!');
}

// ==================== Start ====================

export function initOrganizerView() {
  const form = $('#event-submission-form');
  form.querySelector('fieldset').disabled = false;
  form.addEventListener('submit', submitForm);
  $('#cancel-edit-btn').addEventListener('click', cancelEdit);

  document.addEventListener('ayojon:viewchange', (event) => {
    if (event.detail.view === 'organizer') loadOrganizerListings();
  });
}
