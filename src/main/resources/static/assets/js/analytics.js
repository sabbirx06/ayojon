/* F20 (Sabbir): the attendance dashboard on the Profile page.
   Three number cards at the top and the monthly bar chart below them. */
import { escapeHtml } from './shared.js';
import { countText } from './attendance-places.js';

const MONTH_NAMES = [
  'Jan',
  'Feb',
  'Mar',
  'Apr',
  'May',
  'Jun',
  'Jul',
  'Aug',
  'Sep',
  'Oct',
  'Nov',
  'Dec',
];

// ----- Bar chart sizes, in pixels -----
const BAR_WIDTH = 36;
const SPACE_PER_MONTH = 64;
const MIN_CHART_WIDTH = 420;
const CHART_HEIGHT = 188;
const SIDE_SPACE = 24;
const TOP_SPACE = 28;
const BOTTOM_SPACE = 34;

// ==================== The three cards ====================

export function showAnalyticsBeforeLogin(box) {
  showThreeCards(box, '-', [
    'Log in to see your attendance stats.',
    'Your favourite interests will appear here.',
    'Discover the places you return to.',
  ]);
}

export function showAnalyticsLoading(box) {
  showThreeCards(box, '-', [
    'Loading attendance stats…',
    'Loading top categories…',
    'Loading favourite neighbourhoods…',
  ]);
}

export function showAnalyticsError(box) {
  showThreeCards(box, 'Unavailable', [
    'Attendance analytics could not be loaded. Reopen Profile to retry.',
    'Could not load categories right now.',
    'Could not load neighbourhoods right now.',
  ]);
}

export function showAnalytics(box, data) {
  const total = data.totalAttended || 0;

  let totalMessage = 'Across all attended events.';
  if (total === 0) totalMessage = 'No check-ins yet. Check in to an event to start tracking.';
  if (total === 1) totalMessage = '1 check-in recorded.';

  box.innerHTML =
    card('TOTAL EVENTS ATTENDED', total.toLocaleString('en-BD'), `<p>${totalMessage}</p>`) +
    rankedCard(
      'TOP CATEGORIES',
      data.topCategories || [],
      'Attend events to discover your top categories.',
    ) +
    rankedCard(
      'FAVOURITE NEIGHBOURHOODS',
      data.topAreas || [],
      'Attend events to see your favourite neighbourhoods.',
    );
}

function showThreeCards(box, totalValue, messages) {
  box.innerHTML =
    card('TOTAL EVENTS ATTENDED', totalValue, `<p>${messages[0]}</p>`) +
    card('TOP CATEGORIES', '-', `<p>${messages[1]}</p>`) +
    card('FAVOURITE NEIGHBOURHOODS', '-', `<p>${messages[2]}</p>`);
}

function card(label, value, content) {
  return `
    <article class="card stat-card">
      <span class="field-label">${label}</span>
      <strong>${value}</strong>
      ${content}
    </article>`;
}

/** A card with the winner in big text and the top five listed below it. */
function rankedCard(label, items, emptyMessage) {
  if (items.length === 0) {
    return card(label, '-', `<p>${emptyMessage}</p>`);
  }

  let rows = '';
  for (const item of items) {
    rows += `
      <li>
        <span class="analytics-name">${escapeHtml(item.name)}</span>
        <span class="analytics-count">${Number(item.count)}</span>
      </li>`;
  }
  return card(label, escapeHtml(items[0].name), `<ol class="analytics-breakdown">${rows}</ol>`);
}

// ==================== The monthly bar chart ====================

/** Shows a sentence in place of the chart, for example while it is loading. */
export function showChartMessage(chart, subtitle, message, subtitleText = 'Check-ins per month') {
  subtitle.textContent = subtitleText;
  chart.className = 'chart-placeholder';
  chart.setAttribute('role', 'status');
  chart.innerHTML = `<span>${message}</span>`;
}

export function showMonthlyChart(chart, subtitle, activeMonths) {
  if (activeMonths.length === 0) {
    showChartMessage(
      chart,
      subtitle,
      'No monthly check-ins yet. Check in to an event to see your trend.',
      'No monthly check-ins yet',
    );
    return;
  }

  const months = addEmptyMonths(activeMonths);
  const firstMonth = monthLabel(months[0].month);
  const lastMonth = monthLabel(months[months.length - 1].month);
  subtitle.textContent = months.length === 1 ? firstMonth : `${firstMonth} - ${lastMonth}`;

  let busiest = months[0];
  for (const item of months) {
    if (item.count > busiest.count) busiest = item;
  }

  const neededWidth = SIDE_SPACE * 2 + months.length * SPACE_PER_MONTH;
  const width = Math.max(MIN_CHART_WIDTH, neededWidth);

  let bars = '';
  months.forEach((item, index) => {
    bars += monthBar(item, index, busiest.count);
  });

  chart.className = 'trend-chart-wrap';
  chart.removeAttribute('role');
  chart.innerHTML = `
    <div class="trend-chart-scroll">
      <svg class="trend-chart" viewBox="0 0 ${width} ${CHART_HEIGHT}" role="img"
        aria-label="Monthly attendance chart across ${countText(months.length, 'month')}">
        ${gridLines(width)}
        ${bars}
      </svg>
    </div>
    <p class="muted small trend-summary">Peak month: ${monthLabel(busiest.month)} (${countText(busiest.count, 'check-in')}) · ${countText(activeMonths.length, 'active month')}.</p>`;
}

/** The server skips months without check-ins, so add them with a count of 0. */
function addEmptyMonths(activeMonths) {
  const counts = new Map();
  for (const item of activeMonths) {
    counts.set(item.month, item.count);
  }

  const lastMonth = activeMonths[activeMonths.length - 1].month;
  let [year, month] = activeMonths[0].month.split('-').map(Number);
  const allMonths = [];

  while (true) {
    const key = `${year}-${String(month).padStart(2, '0')}`; // for example "2026-03"
    allMonths.push({ month: key, count: counts.get(key) || 0 });
    if (key >= lastMonth) return allMonths;

    month++;
    if (month > 12) {
      month = 1;
      year++;
    }
  }
}

/** One bar with its number above and its month below. In SVG, y = 0 is the top. */
function monthBar(item, index, highestCount) {
  const bottom = CHART_HEIGHT - BOTTOM_SPACE;
  const tallestBar = bottom - TOP_SPACE;

  const height = Math.round((item.count / highestCount) * tallestBar);
  const top = bottom - height;
  const left = SIDE_SPACE + index * SPACE_PER_MONTH + (SPACE_PER_MONTH - BAR_WIDTH) / 2;
  const middle = left + BAR_WIDTH / 2;
  const label = monthLabel(item.month);

  return `
    <g>
      <rect class="trend-bar" x="${left}" y="${top}" width="${BAR_WIDTH}" height="${height}" rx="4" tabindex="0">
        <title>${label}: ${countText(item.count, 'check-in')}</title>
      </rect>
      <text class="trend-value" x="${middle}" y="${top - 6}" text-anchor="middle">${item.count}</text>
      <text class="trend-axis-label" x="${middle}" y="${bottom + 18}" text-anchor="middle">${label}</text>
    </g>`;
}

/** Three faint horizontal lines: bottom, middle and top. */
function gridLines(width) {
  const bottom = CHART_HEIGHT - BOTTOM_SPACE;
  const middle = (TOP_SPACE + bottom) / 2;

  let lines = '';
  for (const y of [bottom, middle, TOP_SPACE]) {
    lines += `<line x1="${SIDE_SPACE}" y1="${y}" x2="${width - SIDE_SPACE}" y2="${y}" class="trend-grid-line"/>`;
  }
  return lines;
}

/** Turns "2026-11" into "Nov 2026". */
function monthLabel(yearAndMonth) {
  const [year, month] = yearAndMonth.split('-');
  return `${MONTH_NAMES[Number(month) - 1]} ${year}`;
}
