import { escapeHtml, api } from './shared.js';
import { shortDate, priceText, safeUrl } from './event-format.js';

/* --- Nearby events by live GPS location (Nora, F1) ---
   Self-contained: uses the browser's built-in Geolocation API and GET /api/events?lat&lng&radiusKm.
   The cards use the same markup and CSS classes as discover.js, so they look and behave the same
   (poster, date chip, hover effect, click opens the event page). discover.js is not changed. */

const RADIUS_STEPS = [2, 5, 10, 25, 50]; // km, chosen with the slider

const locateButton = document.getElementById('nearby-locate');
const slider = document.getElementById('nearby-radius');
const radiusLabel = document.getElementById('nearby-radius-label');
const statusBox = document.getElementById('nearby-status');
const results = document.getElementById('nearby-results');

if (locateButton && slider && radiusLabel && statusBox && results) {
  let position = null; // { lat, lng } once the browser has given it to us
  let timer = null;
  let latestRequest = 0;

  const radiusKm = () => RADIUS_STEPS[Number(slider.value)] ?? 10;
  const showRadius = () => { radiusLabel.textContent = `${radiusKm()} km`; };
  const say = (text) => { statusBox.textContent = text; };

  function locate() {
    if (!('geolocation' in navigator)) {
      say('Your browser does not support location.');
      return;
    }
    locateButton.disabled = true;
    say('Finding your location…');
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        locateButton.disabled = false;
        position = { lat: pos.coords.latitude, lng: pos.coords.longitude };
        load();
      },
      (error) => {
        locateButton.disabled = false;
        position = null;
        results.innerHTML = '';
        if (error.code === error.PERMISSION_DENIED) {
          say('Location access was denied. Allow it in your browser to see nearby events.');
        } else if (error.code === error.TIMEOUT) {
          say('Finding your location took too long. Please try again.');
        } else {
          say('Your location is not available right now.');
        }
      },
      { enableHighAccuracy: true, timeout: 10000, maximumAge: 60000 }
    );
  }

  async function load() {
    if (!position) return;
    const request = ++latestRequest;
    const km = radiusKm();
    say(`Searching within ${km} km…`);
    const params = new URLSearchParams({ lat: position.lat, lng: position.lng, radiusKm: km });
    try {
      const events = await api(`/api/events?${params}`);
      if (request !== latestRequest) return; // a newer search replaced this one
      if (!events.length) {
        results.innerHTML = '';
        say(`No events within ${km} km. Try a bigger radius.`);
        return;
      }
      say(`${events.length} event${events.length === 1 ? '' : 's'} within ${km} km, closest first.`);
      results.innerHTML = events.map(card).join('');
    } catch (error) {
      if (request !== latestRequest) return;
      results.innerHTML = '';
      say(error.message || 'Could not load nearby events.');
    }
  }

  // Same markup as card() in discover.js, plus the distance after the venue.
  function card(event) {
    const poster = safeUrl(event.posterUrl);
    const distance = event.distanceKm == null ? '' : ` · ${event.distanceKm} km away`;
    return `
      <article class="event-card">
        <div class="event-image">
          ${poster ? `<img src="${escapeHtml(poster)}" alt="" width="700" height="438" loading="lazy">` : ''}
          <span class="date-chip">${escapeHtml(shortDate(event.startTime))}</span>
        </div>
        <div class="event-card-body">
          <span class="event-category">${escapeHtml(event.category)}</span>
          <h3><a class="card-link" href="#event-detail?id=${event.id}">${escapeHtml(event.title)}</a></h3>
          <p class="event-location">⌖ ${escapeHtml(event.venueName)}, ${escapeHtml(event.area)}${escapeHtml(distance)}</p>
          <div class="event-card-meta">
            <span class="event-price"><strong>${escapeHtml(priceText(event.price))}</strong></span>
            ${event.verified ? '<span class="trust-badge">✧ Verified</span>' : ''}
          </div>
        </div>
      </article>`;
  }

  // Some organizer poster links are dead; show the plain card background instead of a broken image.
  results.addEventListener('error', (event) => {
    if (event.target.tagName === 'IMG') event.target.remove();
  }, true);

  locateButton.addEventListener('click', locate);
  slider.addEventListener('input', () => {
    showRadius();
    clearTimeout(timer);
    if (position) timer = setTimeout(load, 300); // wait until the slider stops moving
  });
  showRadius();
}
