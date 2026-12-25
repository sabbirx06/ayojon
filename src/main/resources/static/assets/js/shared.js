/* Small helpers that every other file uses. */

/** Finds the first element that matches, for example $('#toast'). */
export const $ = (selector) => document.querySelector(selector);

/** Finds all elements that match, as an array. */
export const $$ = (selector) => [...document.querySelectorAll(selector)];

/** Makes text safe to put inside HTML, so a title such as "<script>" is shown and never run. */
export function escapeHtml(value) {
  return String(value ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

/** Shows a short message at the bottom of the page for 5 seconds. */
let toastTimer;

export function toast(message) {
  clearTimeout(toastTimer);
  $('#toast').textContent = message;
  $('#toast').hidden = false;
  toastTimer = setTimeout(() => {
    $('#toast').hidden = true;
  }, 5000);
}

// ==================== Talking to the server ====================

// Spring Security asks for this secret token on every request that changes something.
// It proves that the request came from our own page.
let csrf = null;

export function resetCsrf() {
  csrf = null;
}

async function loadCsrf() {
  const response = await fetch('/api/auth/csrf', { cache: 'no-store' });
  if (!response.ok) {
    throw new Error('Could not start a secure session. Refresh and try again.');
  }
  csrf = await response.json();
}

/**
 * Sends a request and returns the JSON answer.
 * Throws an Error with a readable message and the HTTP status if the server says no.
 */
export async function api(path, options = {}) {
  const headers = { ...options.headers };

  const changesData = options.method && options.method !== 'GET';
  if (changesData) {
    if (!csrf) await loadCsrf();
    headers[csrf.headerName] = csrf.token;
  }

  const response = await fetch(path, { ...options, headers, cache: 'no-store' });

  let body = null;
  if (response.status !== 204) {
    // 204 means "done, nothing to send back".
    body = await response.json().catch(() => null);
  }

  if (!response.ok) {
    if (response.status === 403) resetCsrf();

    const error = new Error(body?.message || defaultErrorMessage(response.status));
    error.status = response.status;
    throw error;
  }
  return body;
}

function defaultErrorMessage(status) {
  if (status === 403) return 'Your session has expired. Please try again.';
  return 'The request could not be completed. Please try again.';
}
