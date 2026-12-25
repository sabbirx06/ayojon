/* F2, F19 and F20 (Sabbir): asks the server for the data and passes it to the file that shows it.
     Discover page: recommendations.js
     Profile page:  analytics.js, attendance-places.js and heat-map.js */
import { api } from './shared.js';
import { showRecommendations } from './recommendations.js';
import { groupByPlace, placesHtml } from './attendance-places.js';
import {
  showAnalytics,
  showAnalyticsBeforeLogin,
  showAnalyticsError,
  showAnalyticsLoading,
  showChartMessage,
  showMonthlyChart,
} from './analytics.js';

/** Loads the map code only when it is needed, because the map library is large. */
async function loadStreetMap() {
  const heatMapFile = await import('./heat-map.js');
  return heatMapFile.drawHeatMap;
}

/**
 * boxes: the page elements to fill (map, picks, analytics, trend, trendSubtitle).
 * getUser: returns the logged-in user, or null.
 */
export function createInsights({
  getUser,
  request = api,
  loadHeatMap = loadStreetMap,
  onCardsRendered = () => {},
  ...boxes
}) {
  let currentView = '';
  let heatMap = null;

  // Goes up by one on every page change. A slow answer that belongs to an older
  // number is ignored, so it can never appear on the wrong page or after logout.
  let visitNumber = 0;

  /** Runs whenever the user opens another page, logs in or logs out. */
  async function navigate(view) {
    currentView = view;
    visitNumber++;
    clearEverything();

    const user = getUser();
    if (!user) return;

    const myVisit = visitNumber;
    const isStillOpen = () => myVisit === visitNumber && getUser() === user;

    if (view === 'discover') await loadDiscover(isStillOpen);
    if (view === 'profile') await loadProfile(isStillOpen);
  }

  function clearEverything() {
    if (heatMap) heatMap.remove();
    heatMap = null;
    boxes.map.replaceChildren();
    boxes.picks.replaceChildren();

    if (boxes.analytics) {
      showAnalyticsBeforeLogin(boxes.analytics);
      showChartMessage(boxes.trend, boxes.trendSubtitle, 'Good memories take a little time.');
    }
  }

  // ==================== Discover page (F19) ====================

  async function loadDiscover(isStillOpen) {
    boxes.picks.textContent = 'Loading recommendations…';
    try {
      const events = await request('/api/insights/recommendations');
      if (!isStillOpen()) return;
      showRecommendations(boxes.picks, events);
      onCardsRendered();
    } catch {
      if (!isStillOpen()) return;
      boxes.picks.textContent = 'Recommendations could not be loaded. Reopen Discover to retry.';
    }
  }

  // ==================== Profile page (F2 and F20) ====================

  async function loadProfile(isStillOpen) {
    // Both start together, so a problem with one does not stop the other.
    const analyticsDone = boxes.analytics ? loadAnalytics(isStillOpen) : null;
    await loadMap(isStillOpen);
    await analyticsDone;
  }

  async function loadAnalytics(isStillOpen) {
    showAnalyticsLoading(boxes.analytics);
    showChartMessage(boxes.trend, boxes.trendSubtitle, 'Loading monthly attendance…');
    try {
      const data = await request('/api/insights/analytics');
      if (!isStillOpen()) return;
      showAnalytics(boxes.analytics, data);
      showMonthlyChart(boxes.trend, boxes.trendSubtitle, data.monthlyTrends || []);
    } catch {
      if (!isStillOpen()) return;
      showAnalyticsError(boxes.analytics);
      showChartMessage(
        boxes.trend,
        boxes.trendSubtitle,
        'Monthly attendance could not be loaded. Reopen Profile to retry.',
      );
    }
  }

  async function loadMap(isStillOpen) {
    boxes.map.textContent = 'Loading attendance locations…';

    let places;
    try {
      places = groupByPlace(await request('/api/insights/heatmap'));
    } catch {
      if (!isStillOpen()) return;
      boxes.map.textContent = 'Attendance map could not be loaded. Reopen Profile to retry.';
      return;
    }

    if (!isStillOpen()) return;
    if (places.length === 0) {
      boxes.map.textContent =
        'No attendance locations yet. Check in to an event to build your map.';
      return;
    }

    boxes.map.innerHTML = placesHtml(places);
    await showStreetMap(places, isStillOpen);
  }

  async function showStreetMap(places, isStillOpen) {
    const mapBox = boxes.map.querySelector('[data-chart]');
    const status = boxes.map.querySelector('[data-map-status]');
    const list = boxes.map.querySelector('[data-locations]');

    function onTileError() {
      status.textContent =
        'Some street map images could not be loaded. Your places are still listed here.';
    }

    try {
      const drawHeatMap = await loadHeatMap();
      if (!isStillOpen()) return;
      heatMap = drawHeatMap(mapBox, places, { onTileError });
    } catch {
      if (!isStillOpen()) return;
      mapBox.hidden = true;
      status.textContent = 'The street map could not be loaded. Your places are still listed here.';
      return;
    }

    list.addEventListener('click', (event) => {
      const button = event.target.closest('[data-place]');
      if (button) heatMap.focus(Number(button.dataset.place));
    });
  }

  // ==================== Used by insights-wiring.js ====================

  function sessionChanged() {
    return navigate(currentView);
  }

  function bookmarksChanged() {
    if (currentView === 'discover') return navigate(currentView);
  }

  return { navigate, sessionChanged, bookmarksChanged };
}
