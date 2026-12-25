/* F2 (Sabbir): draws the street map and the coloured heat on top of it.
   Leaflet is the map library. It gives us the map, zoom buttons, markers and popups. */
import { escapeHtml } from './shared.js';
import { countText, eventLinks } from './attendance-places.js';
import './vendor/leaflet/leaflet.js';

const L = window.L;

// ----- Settings that are safe to change -----
const GLOW_RADIUS = 46; // size of each glow, in pixels
const MAX_START_ZOOM = 14; // how close the map may open (bigger = closer)
const PLACE_ZOOM = 15; // how close it goes when you choose a place
const HEAT_COLOURS = [
  { position: 0, colour: '#2563eb' }, // few check-ins: blue
  { position: 0.35, colour: '#22d3ee' }, // light blue
  { position: 0.6, colour: '#facc15' }, // yellow
  { position: 1, colour: '#ef4444' }, // many check-ins: red
];

/**
 * Draws the map inside the container.
 * Returns two functions: focus(index) moves to one place, remove() deletes the map.
 */
export function drawHeatMap(container, places, { onTileError }) {
  const animate = !window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  const map = createStreetMap(container, places, animate, onTileError);

  try {
    addHeat(map, places);
  } catch (error) {
    map.remove();
    throw error;
  }

  const markers = places.map((place, index) => addMarker(map, place, index));

  function focus(index) {
    // On phones the list is below the map, so scroll back up to the map first.
    container.scrollIntoView({ block: 'nearest' });

    const zoom = Math.max(map.getZoom(), PLACE_ZOOM);
    map.setView(markers[index].getLatLng(), zoom, { animate });
    markers[index].openPopup();
  }

  function remove() {
    map.remove();
  }

  return { focus, remove };
}

/** Step 1: the street map, zoomed so that every place is visible. */
function createStreetMap(container, places, animate, onTileError) {
  const map = L.map(container, {
    scrollWheelZoom: false, // otherwise scrolling the page would zoom the map
    zoomAnimation: animate,
    fadeAnimation: animate,
    markerZoomAnimation: animate,
  });

  const positions = places.map((place) => [place.latitude, place.longitude]);
  map.fitBounds(positions, { padding: [45, 45], maxZoom: MAX_START_ZOOM, animate: false });

  // The street pictures are small square images ("tiles") from OpenStreetMap.
  const tiles = L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19,
    attribution:
      '&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">OpenStreetMap</a> contributors',
  });
  tiles.once('tileerror', onTileError);
  tiles.addTo(map);

  return map;
}

/** Step 2: a transparent drawing layer with one glow per place. */
function addHeat(map, places) {
  const canvas = L.DomUtil.create('canvas', 'leaflet-zoom-hide', map.createPane('heat'));
  const pen = canvas.getContext('2d', { willReadFrequently: true });
  const colours = createColourTable();
  const highestCount = Math.max(...places.map((place) => place.count));

  function draw() {
    const size = map.getSize();
    if (size.x === 0 || size.y === 0) return;

    // Setting the size also clears the previous drawing.
    canvas.width = size.x;
    canvas.height = size.y;
    L.DomUtil.setPosition(canvas, map.containerPointToLayerPoint([0, 0]));

    for (const place of places) {
      const point = map.latLngToContainerPoint([place.latitude, place.longitude]);
      drawGlow(pen, point.x, point.y, heatStrength(place.count, highestCount));
    }
    colourGlows(pen, size, colours);
  }

  map.on('move zoomend resize', draw);
  draw();
}

/** How strong one glow is, from 0.35 (one check-in) up to 1 (the most visited place). */
export function heatStrength(count, highestCount) {
  // "At least 4" means a place needs 5 check-ins before it can turn fully red by itself.
  const range = Math.max(highestCount - 1, 4);
  return 0.35 + (0.65 * (count - 1)) / range;
}

/** Draws a round black glow that fades to nothing. Overlapping glows add up. */
function drawGlow(pen, x, y, strength) {
  const gradient = pen.createRadialGradient(x, y, 0, x, y, GLOW_RADIUS);
  gradient.addColorStop(0, `rgba(0,0,0,${strength})`);
  gradient.addColorStop(1, 'rgba(0,0,0,0)');

  pen.fillStyle = gradient;
  pen.fillRect(x - GLOW_RADIUS, y - GLOW_RADIUS, GLOW_RADIUS * 2, GLOW_RADIUS * 2);
}

/** Replaces the black glows with colours: the darker the pixel, the hotter the colour. */
function colourGlows(pen, size, colours) {
  const image = pen.getImageData(0, 0, size.x, size.y);
  const pixels = image.data;

  // Every pixel uses 4 numbers: red, green, blue and alpha (how solid it is), each 0 to 255.
  for (let i = 0; i < pixels.length; i += 4) {
    const heat = pixels[i + 3];
    if (heat === 0) continue;

    pixels[i] = colours[heat * 4];
    pixels[i + 1] = colours[heat * 4 + 1];
    pixels[i + 2] = colours[heat * 4 + 2];
    pixels[i + 3] = Math.min(heat * 2, 200); // never fully solid, so streets stay visible
  }

  pen.putImageData(image, 0, 0);
}

/** A strip of 256 colours from blue to red. Heat 0 is the first colour and 255 is the last. */
function createColourTable() {
  const strip = document.createElement('canvas');
  strip.width = 256;
  strip.height = 1;

  const pen = strip.getContext('2d');
  const gradient = pen.createLinearGradient(0, 0, 256, 0);
  for (const stop of HEAT_COLOURS) {
    gradient.addColorStop(stop.position, stop.colour);
  }

  pen.fillStyle = gradient;
  pen.fillRect(0, 0, 256, 1);
  return pen.getImageData(0, 0, 256, 1).data;
}

/** Step 3: a numbered circle with a popup that lists the events. */
function addMarker(map, place, index) {
  const number = String(index + 1);
  const marker = L.marker([place.latitude, place.longitude], {
    title: `${number}. ${place.area}`,
    icon: L.divIcon({ className: 'heat-spot', html: number, iconSize: [24, 24] }),
  });

  marker.bindPopup(`
    <strong>${escapeHtml(place.area)}</strong><br>
    ${countText(place.count, 'check-in')}
    <ul>${eventLinks(place.events)}</ul>`);
  marker.addTo(map);
  return marker;
}
