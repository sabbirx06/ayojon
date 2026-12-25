/* F2, F19 and F20 (Sabbir): connects insights.js to the page and says when to load. */
import { $ } from './shared.js';
import { currentUser } from './auth.js';
import { createInsights } from './insights.js';

const insights = createInsights({
  map: $('#attendance-heat-map'),
  picks: $('#recommended-events'),
  analytics: $('#attendance-analytics-container'),
  trend: $('#attendance-trend-chart'),
  trendSubtitle: $('#attendance-trend-subtitle'),
  getUser: () => currentUser,
  onCardsRendered: () => document.dispatchEvent(new CustomEvent('ayojon:cardsrendered')),
});
document.addEventListener('ayojon:viewchange', (event) => insights.navigate(event.detail.view));
document.addEventListener('ayojon:sessionchange', () => insights.sessionChanged());
let refreshTimer;
document.addEventListener('ayojon:bookmarkschange', () => {
  clearTimeout(refreshTimer);
  refreshTimer = setTimeout(() => insights.bookmarksChanged(), 150);
});
