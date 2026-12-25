/* F2 (Sabbir): groups check-ins by place and shows the list beside the heat map.
   The map itself is drawn in heat-map.js. */
import { escapeHtml } from './shared.js';

/** Joins events held at the same spot, so each place appears once with its total check-ins. */
export function groupByPlace(rows) {
  const places = new Map();

  for (const row of rows) {
    const hasLocation = Number.isFinite(row.latitude) && Number.isFinite(row.longitude);
    if (!hasLocation) continue;

    // 4 decimal places is about 11 metres, so tiny differences still count as the same place.
    const key = `${row.latitude.toFixed(4)},${row.longitude.toFixed(4)}`;

    if (!places.has(key)) {
      places.set(key, {
        area: row.area,
        latitude: row.latitude,
        longitude: row.longitude,
        count: 0,
        events: [],
      });
    }

    const place = places.get(key);
    place.count += row.checkInCount;
    place.events.push(row);
  }

  return [...places.values()];
}

/** The empty map box on the left and the list of places on the right. */
export function placesHtml(places) {
  let eventTotal = 0;
  let listItems = '';

  places.forEach((place, index) => {
    eventTotal += place.events.length;
    listItems += `
      <li class="map-location">
        <span class="map-location-number">${index + 1}</span>
        <div>
          <button type="button" data-place="${index}">${escapeHtml(place.area)}</button>
          <p class="muted small">${countText(place.count, 'check-in')}</p>
          <ul>${eventLinks(place.events)}</ul>
        </div>
      </li>`;
  });

  return `
    <div class="attendance-map-layout">
      <div data-chart class="heat-map" role="region"
        aria-label="Street map of places you've attended" aria-live="off"></div>

      <div class="attendance-map-details">
        <h3>Places you've attended</h3>
        <p class="muted small">
          ${countText(eventTotal, 'attended event')} at ${countText(places.length, 'location')}.
          Choose a place to find it on the map.
        </p>
        <p data-map-status class="muted small" role="status"></p>
        <ol data-locations>${listItems}</ol>
        <p class="map-legend">Fewer <span aria-hidden="true"></span> More check-ins</p>
        <p class="muted small">Your check-ins only, not live crowd density.</p>
      </div>
    </div>`;
}

/** One link per event, used by the list and by the map popups. */
export function eventLinks(events) {
  let html = '';
  for (const event of events) {
    html += `<li><a href="#event-detail?id=${Number(event.eventId)}">${escapeHtml(event.title)}</a></li>`;
  }
  return html;
}

/** countText(1, 'check-in') gives "1 check-in"; countText(2, 'check-in') gives "2 check-ins". */
export function countText(count, word) {
  return count === 1 ? `1 ${word}` : `${count} ${word}s`;
}
