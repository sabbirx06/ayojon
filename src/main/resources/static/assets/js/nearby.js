/* F1 (Nora): events near you.
   The browser gives us the position, the server finds the events inside the chosen radius. */
import { $, api } from './shared.js';
import { eventCard, hideBrokenPosters } from './event-card.js';

const RADIUS_STEPS = [2, 5, 10, 25, 50]; // km, one for each position of the slider

const locateButton = $('#nearby-locate');
const slider = $('#nearby-radius');
const results = $('#nearby-results');

let position = null; // { lat, lng } after the browser found it
let searchNumber = 0;
let sliderTimer = null;

function radiusKm() {
  return RADIUS_STEPS[Number(slider.value)];
}

function showRadius() {
  $('#nearby-radius-label').textContent = `${radiusKm()} km`;
}

function showStatus(text) {
  $('#nearby-status').textContent = text;
}

// ==================== Step 1: ask the browser for the position ====================

function findPosition() {
  if (!('geolocation' in navigator)) {
    showStatus('Your browser does not support location.');
    return;
  }
  locateButton.disabled = true;
  showStatus('Finding your location…');
  navigator.geolocation.getCurrentPosition(positionFound, positionFailed, {
    enableHighAccuracy: true,
    timeout: 10000, // give up after 10 seconds
    maximumAge: 60000, // a position from the last minute is good enough
  });
}

function positionFound(answer) {
  locateButton.disabled = false;
  position = { lat: answer.coords.latitude, lng: answer.coords.longitude };
  searchNearby();
}

function positionFailed(error) {
  locateButton.disabled = false;
  position = null;
  results.innerHTML = '';

  if (error.code === error.PERMISSION_DENIED) {
    showStatus('Location access was denied. Allow it in your browser to see nearby events.');
  } else if (error.code === error.TIMEOUT) {
    showStatus('Finding your location took too long. Please try again.');
  } else {
    showStatus('Your location is not available right now.');
  }
}

// ==================== Step 2: ask the server for events ====================

async function searchNearby() {
  searchNumber++;
  const thisSearch = searchNumber;
  const km = radiusKm();
  showStatus(`Searching within ${km} km…`);

  try {
    const params = new URLSearchParams({ lat: position.lat, lng: position.lng, radiusKm: km });
    const events = await api(`/api/events?${params}`);
    if (thisSearch !== searchNumber) return; // a newer search has started

    results.innerHTML = events.map((event) => eventCard(event)).join('');
    if (events.length === 0) {
      showStatus(`No events within ${km} km. Try a bigger radius.`);
      return;
    }
    const countText = events.length === 1 ? '1 event' : `${events.length} events`;
    showStatus(`${countText} within ${km} km, closest first.`);
    document.dispatchEvent(new CustomEvent('ayojon:cardsrendered')); // fills in the ♡ buttons
  } catch (error) {
    if (thisSearch !== searchNumber) return;
    results.innerHTML = '';
    showStatus(error.message || 'Could not load nearby events.');
  }
}

// ==================== Buttons ====================

locateButton.addEventListener('click', findPosition);

slider.addEventListener('input', () => {
  showRadius();
  clearTimeout(sliderTimer);
  if (position) sliderTimer = setTimeout(searchNearby, 300); // wait until the slider stops moving
});

hideBrokenPosters(results);
showRadius();
