import {escapeHtml} from './shared.js';
import './vendor/leaflet/leaflet.js';

const L = window.L;
const RADIUS = 46;

// One check-in stays cool; five or more at a place (or overlapping places) heat up to red.
export const heatStrength = (count, max) => 0.35 + 0.65 * (count - 1) / Math.max(max - 1, 4);

function palette() {
  const ctx = Object.assign(document.createElement('canvas'), {width:256, height:1}).getContext('2d');
  const ramp = ctx.createLinearGradient(0, 0, 256, 0);
  [[0,'#2563eb'], [.35,'#22d3ee'], [.6,'#facc15'], [1,'#ef4444']].forEach(stop => ramp.addColorStop(...stop));
  ctx.fillStyle = ramp;
  ctx.fillRect(0, 0, 256, 1);
  return ctx.getImageData(0, 0, 256, 1).data;
}

// Radial gradients add up in the alpha channel, then each pixel is coloured by its total.
function addHeat(map, locations) {
  const canvas = L.DomUtil.create('canvas', 'leaflet-zoom-hide', map.createPane('heat'));
  const ctx = canvas.getContext('2d', {willReadFrequently:true});
  const colours = palette();
  const max = Math.max(...locations.map(place => place.count));
  const draw = () => {
    const size = map.getSize();
    if (!size.x || !size.y) return;
    canvas.width = size.x;
    canvas.height = size.y;
    L.DomUtil.setPosition(canvas, map.containerPointToLayerPoint([0, 0]));
    for (const place of locations) {
      const {x, y} = map.latLngToContainerPoint([place.latitude, place.longitude]);
      const glow = ctx.createRadialGradient(x, y, 0, x, y, RADIUS);
      glow.addColorStop(0, `rgba(0,0,0,${heatStrength(place.count, max)})`);
      glow.addColorStop(1, 'rgba(0,0,0,0)');
      ctx.fillStyle = glow;
      ctx.fillRect(x - RADIUS, y - RADIUS, RADIUS * 2, RADIUS * 2);
    }
    const image = ctx.getImageData(0, 0, size.x, size.y);
    const pixels = image.data;
    for (let i = 0; i < pixels.length; i += 4) {
      const heat = pixels[i + 3];
      if (!heat) continue;
      pixels.set(colours.subarray(heat * 4, heat * 4 + 3), i);
      pixels[i + 3] = Math.min(heat * 2, 200);
    }
    ctx.putImageData(image, 0, 0);
  };
  map.on('move zoomend resize', draw);
  draw();
}

/** Draws the street map; returns {focus(index), remove()}. */
export function drawHeatMap(container, locations, {onTileError}) {
  const animate = !window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  // Wheel zoom stays off so the map does not trap page scrolling.
  const map = L.map(container, {scrollWheelZoom:false, zoomAnimation:animate, fadeAnimation:animate, markerZoomAnimation:animate});
  map.fitBounds(locations.map(place => [place.latitude, place.longitude]), {padding:[45, 45], maxZoom:14, animate:false});
  L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom:19, attribution:'&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">OpenStreetMap</a> contributors'
  }).once('tileerror', onTileError).addTo(map);
  try {
    addHeat(map, locations);
  } catch (error) {
    map.remove();
    throw error;
  }
  const markers = locations.map((place, i) => L.marker([place.latitude, place.longitude], {
    title:`${i + 1}. ${place.area}`,
    icon:L.divIcon({className:'heat-spot', html:String(i + 1), iconSize:[24, 24]})
  }).bindPopup(`<strong>${escapeHtml(place.area)}</strong><br>${place.count} check-in${place.count === 1 ? '' : 's'}
    <ul>${place.events.map(event => `<li><a href="#event-detail?id=${Number(event.eventId)}">${escapeHtml(event.title)}</a></li>`).join('')}</ul>`)
    .addTo(map));
  return {
    focus(index) {
      container.scrollIntoView({block:'nearest'}); // On phones the list sits below the map.
      map.setView(markers[index].getLatLng(), Math.max(map.getZoom(), 15), {animate});
      markers[index].openPopup();
    },
    remove:() => map.remove()
  };
}
