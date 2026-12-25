/* Login, sign up and logout. currentUser is the logged-in user, or null for a guest. */
import { $, escapeHtml, toast, api, resetCsrf } from './shared.js';

export let currentUser = null;
export let sessionLoading = true; // true until the server told us who is logged in

let isSignup = false; // the same form is used for login and for sign up

// ==================== The form ====================

function prepareForm(params) {
  $('#auth-form').reset();
  $('#auth-feedback').hidden = true;
  showPassword(false);

  // Only sign up asks for a name and a role.
  $('#name-field').hidden = !isSignup;
  $('#name-field input').required = isSignup;
  $('#name-field input').disabled = !isSignup;
  $('#role-field').hidden = !isSignup;
  $('#role-field select').disabled = !isSignup;
  $('#role-field select').value = params.get('role') === 'organizer' ? 'organizer' : 'user';

  if (isSignup) {
    $('#auth-title').textContent = 'Good things start here.';
    $('#auth-subtitle').textContent = 'A little more discovery. A little more connection.';
    $('#auth-submit').textContent = 'Create account ↗';
    $('#auth-switch').innerHTML = 'Already have an account? <a href="#login">Log in</a>';
    $('#password').autocomplete = 'new-password';
  } else {
    $('#auth-title').textContent = 'Welcome back.';
    $('#auth-subtitle').textContent = 'Your next good memory is waiting.';
    $('#auth-submit').textContent = 'Log in ↗';
    $('#auth-switch').innerHTML = 'New to Ayojon? <a href="#signup">Create an account</a>';
    $('#password').autocomplete = 'current-password';
  }
}

function showPassword(visible) {
  const button = $('#show-password');
  $('#password').type = visible ? 'text' : 'password';
  button.textContent = visible ? 'Hide' : 'Show';
  button.setAttribute('aria-label', visible ? 'Hide password' : 'Show password');
  button.setAttribute('aria-pressed', String(visible));
}

async function submitForm(event) {
  event.preventDefault(); // stop the browser from reloading the page
  const button = $('#auth-submit');
  button.disabled = true;
  $('#auth-feedback').hidden = true;

  const values = Object.fromEntries(new FormData($('#auth-form')));
  values.email = values.email.trim().toLowerCase();
  try {
    if (isSignup) await signup(values);
    await login(values.email, values.password);
    $('#auth-form').reset();
    location.hash = 'discover';
    toast(`Welcome, ${currentUser.name}. You’re signed in.`);
  } catch (error) {
    $('#auth-feedback').textContent = error.message;
    $('#auth-feedback').hidden = false;
    $('#password').value = '';
  } finally {
    button.disabled = false;
  }
}

// ==================== Talking to the server ====================

async function signup(values) {
  await api('/api/auth/signup', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(values),
  });
}

async function login(email, password) {
  // Spring Security reads the login as form data, not as JSON.
  await api('/api/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ email, password }),
  });
  resetCsrf(); // the server makes a new CSRF token after every login

  const session = await api('/api/auth/me');
  if (!session.authenticated) {
    throw new Error('Could not restore your account. Please log in again.');
  }
  setUser(session.user);
}

async function logout(button) {
  button.disabled = true;
  try {
    await api('/api/auth/logout', { method: 'POST' });
    resetCsrf();
    setUser(null);
    location.hash = 'landing';
    toast('You’re logged out. See you at the next gathering.');
  } catch (error) {
    toast(error.message);
    button.disabled = false;
  }
}

/** Runs once when the page opens: is somebody still logged in from before? */
async function loadSession() {
  try {
    const session = await api('/api/auth/me');
    setUser(session.authenticated ? session.user : null);
  } catch {
    toast('Your session could not be loaded. Please refresh before logging in.');
  } finally {
    sessionLoading = false;
    document.dispatchEvent(new CustomEvent('ayojon:sessionready'));
  }
}

/** Remembers the user, updates the menu, and tells every other file. */
function setUser(user) {
  currentUser = user;
  document.documentElement.dataset.userRole = user ? user.role : '';

  if (user) {
    const firstLetter = escapeHtml(user.name.slice(0, 1).toUpperCase());
    $('#nav-auth').innerHTML = `
      <a class="avatar nav-avatar" href="#profile" aria-label="Your profile">${firstLetter}</a>
      <button class="logout-button" type="button">Log out</button>`;
  } else {
    $('#nav-auth').innerHTML = `
      <a href="#login" class="text-link">Log in</a>
      <a href="#signup" class="btn btn-sm btn-primary">Sign up ↗</a>`;
  }
  document.dispatchEvent(new CustomEvent('ayojon:sessionchange'));
}

// ==================== Buttons ====================

$('#auth-form').addEventListener('submit', submitForm);

$('#show-password').addEventListener('click', () => {
  const isHidden = $('#password').type === 'password';
  showPassword(isHidden);
});

$('#nav-auth').addEventListener('click', (event) => {
  const button = event.target.closest('.logout-button');
  if (button) logout(button);
});

document.addEventListener('ayojon:viewchange', ({ detail }) => {
  if (detail.view !== 'auth') return;
  isSignup = detail.name === 'signup';
  prepareForm(detail.params);
});

export function initAuth() {
  loadSession();
}
