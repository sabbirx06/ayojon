import {api, escapeHtml} from './shared.js';
import {shortDate, priceText, safeUrl} from './event-format.js';

const MONTH_NAMES = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

function formatMonthLabel(month) {
  const match = /^(\d{4})-(\d{2})$/.exec(String(month || ''));
  if (!match) return String(month || '');
  const index = Number(match[2]) - 1;
  return index >= 0 && index < 12 ? `${MONTH_NAMES[index]} ${match[1]}` : String(month);
}

function renderRankedCard(label, items, emptyText) {
  if (!items.length) {
    return `<article class="card stat-card"><span class="field-label">${label}</span><strong>—</strong><p>${emptyText}</p></article>`;
  }
  return `<article class="card stat-card"><span class="field-label">${label}</span><strong>${escapeHtml(items[0].name)}</strong>
    <ol class="analytics-breakdown">${items.map(item => `<li><span class="analytics-name">${escapeHtml(item.name)}</span><span class="analytics-count">${Number(item.count || 0)}</span></li>`).join('')}</ol></article>`;
}

// Loaded on demand: only Profile needs the map library.
const loadStreetMap = async () => (await import('./heat-map.js')).drawHeatMap;

// Read-only personal insights. Requests are invalidated on every route/session change.
export function createInsights({map, picks, analytics = null, trend = null, trendSubtitle = null, request = api, loadHeatMap = loadStreetMap, getUser, onCardsRendered = () => {}}) {
  let version = 0;
  let view = '';
  let heatMap = null;

  async function renderMap(rows, isCurrent) {
    const groups = new Map();
    for (const row of rows) {
      if (!Number.isFinite(row.latitude) || !Number.isFinite(row.longitude)) continue;
      const key = `${row.latitude.toFixed(4)},${row.longitude.toFixed(4)}`;
      const group = groups.get(key) || {...row, count:0, events:[]};
      group.count += row.checkInCount;
      group.events.push(row);
      groups.set(key, group);
    }
    const locations = [...groups.values()];
    if (!locations.length) {
      map.textContent = 'No attendance locations yet. Check in to an event to build your map.';
      return;
    }
    const total = locations.reduce((sum, place) => sum + place.events.length, 0);
    map.innerHTML = `<div class="attendance-map-layout">
      <div data-chart class="heat-map" role="region" aria-label="Street map of places you've attended" aria-live="off"></div>
      <div class="attendance-map-details">
        <h3>Places you've attended</h3>
        <p class="muted small">${total} attended event${total===1?'':'s'} at ${locations.length} location${locations.length===1?'':'s'}. Choose a place to find it on the map.</p>
        <p data-map-status class="muted small" role="status"></p>
        <ol data-locations>${locations.map((place,i)=>`<li class="map-location"><span class="map-location-number">${i+1}</span><div>
          <button type="button" data-place="${i}">${escapeHtml(place.area)}</button><p class="muted small">${place.count} check-in${place.count===1?'':'s'}</p>
          <ul>${place.events.map(event=>`<li><a href="#event-detail?id=${Number(event.eventId)}">${escapeHtml(event.title)}</a></li>`).join('')}</ul></div></li>`).join('')}</ol>
        <p class="map-legend">Fewer <span aria-hidden="true"></span> More check-ins</p>
        <p class="muted small">Your check-ins only, not live crowd density.</p>
      </div></div>`;
    const status = map.querySelector('[data-map-status]');
    const chart = map.querySelector('[data-chart]');
    try {
      const draw = await loadHeatMap();
      if (!isCurrent()) return;
      heatMap = draw(chart, locations, {
        onTileError:() => { status.textContent = 'Some street map images could not be loaded. Your places are still listed here.'; }
      });
      map.querySelector('[data-locations]').addEventListener('click', event => {
        const button = event.target.closest('[data-place]');
        if (button) heatMap?.focus(Number(button.dataset.place));
      });
    } catch {
      if (!isCurrent()) return;
      chart.hidden = true;
      status.textContent = 'The street map could not be loaded. Your places are still listed here.';
    }
  }

  function resetAnalytics() {
    if (analytics) {
      analytics.innerHTML = `<article class="card stat-card"><span class="field-label">TOTAL EVENTS ATTENDED</span><strong>—</strong><p>Log in to see your attendance stats.</p></article>
        <article class="card stat-card"><span class="field-label">TOP CATEGORIES</span><strong>—</strong><p>Your favourite interests will appear here.</p></article>
        <article class="card stat-card"><span class="field-label">FAVOURITE NEIGHBOURHOODS</span><strong>—</strong><p>Discover the places you return to.</p></article>`;
    }
    if (trendSubtitle) trendSubtitle.textContent = 'Check-ins per month';
    if (trend) {
      trend.className = 'chart-placeholder';
      trend.setAttribute('role', 'img');
      trend.setAttribute('aria-label', 'Monthly attendance chart placeholder, no data');
      trend.innerHTML = '<span>Good memories take a little time.</span>';
    }
  }

  function setAnalyticsLoading() {
    if (analytics) {
      analytics.innerHTML = `<article class="card stat-card"><span class="field-label">TOTAL EVENTS ATTENDED</span><strong>—</strong><p>Loading attendance stats…</p></article>
        <article class="card stat-card"><span class="field-label">TOP CATEGORIES</span><strong>—</strong><p>Loading top categories…</p></article>
        <article class="card stat-card"><span class="field-label">FAVOURITE NEIGHBOURHOODS</span><strong>—</strong><p>Loading favourite neighbourhoods…</p></article>`;
    }
    if (trendSubtitle) trendSubtitle.textContent = 'Check-ins per month';
    if (trend) {
      trend.className = 'chart-placeholder';
      trend.setAttribute('role', 'status');
      trend.removeAttribute('aria-label');
      trend.innerHTML = '<span>Loading monthly attendance…</span>';
    }
  }

  function renderAnalytics(data) {
    if (!analytics) return;
    const total = Number(data?.totalAttended || 0);
    const categories = Array.isArray(data?.topCategories) ? data.topCategories : [];
    const areas = Array.isArray(data?.topAreas) ? data.topAreas : [];
    const totalNote = total === 0
      ? 'No check-ins yet. Check in to an event to start tracking.'
      : total === 1
        ? '1 check-in recorded.'
        : 'Across all attended events.';
    analytics.innerHTML = `<article class="card stat-card"><span class="field-label">TOTAL EVENTS ATTENDED</span><strong>${total.toLocaleString('en-BD')}</strong><p>${totalNote}</p></article>
      ${renderRankedCard('TOP CATEGORIES', categories, 'Attend events to discover your top categories.')}
      ${renderRankedCard('FAVOURITE NEIGHBOURHOODS', areas, 'Attend events to see your favourite neighbourhoods.')}`;
  }

  function renderTrend(data) {
    if (!trend) return;
    const months = Array.isArray(data?.monthlyTrends) ? data.monthlyTrends : [];
    if (trendSubtitle) {
      trendSubtitle.textContent = !months.length
        ? 'No monthly check-ins yet'
        : months.length === 1
          ? formatMonthLabel(months[0].month)
          : `${formatMonthLabel(months[0].month)} – ${formatMonthLabel(months[months.length - 1].month)}`;
    }
    if (!months.length) {
      trend.className = 'chart-placeholder';
      trend.setAttribute('role', 'img');
      trend.setAttribute('aria-label', 'Monthly attendance chart, no check-ins yet');
      trend.innerHTML = '<span>No monthly check-ins yet. Check in to an event to see your trend.</span>';
      return;
    }
    trend.className = 'trend-chart-wrap';
    trend.removeAttribute('role');
    trend.removeAttribute('aria-label');
    const barSlot = 64;
    const padLeft = 24;
    const padRight = 24;
    const padTop = 28;
    const padBottom = 34;
    const chartHeight = 188;
    const plotHeight = chartHeight - padTop - padBottom;
    const width = Math.max(420, padLeft + padRight + months.length * barSlot);
    const maxCount = Math.max(...months.map(m => Number(m.count || 0)), 1);
    const barWidth = Math.min(36, Math.max(20, barSlot - 24));
    const baselineY = padTop + plotHeight;
    const gridLines = [0, 0.5, 1].map(frac => {
      const y = Math.round(padTop + plotHeight * (1 - frac));
      return `<line x1="${padLeft}" y1="${y}" x2="${width - padRight}" y2="${y}" class="trend-grid-line"/>`;
    }).join('');
    const bars = months.map((item, i) => {
      const count = Number(item.count || 0);
      const label = formatMonthLabel(item.month);
      const height = count > 0 ? Math.max(4, Math.round((count / maxCount) * plotHeight)) : 0;
      const x = Math.round(padLeft + i * barSlot + (barSlot - barWidth) / 2);
      const y = baselineY - height;
      const cx = Math.round(x + barWidth / 2);
      return `<g>
        <rect class="trend-bar" x="${x}" y="${y}" width="${barWidth}" height="${height}" rx="4" tabindex="0"><title>${escapeHtml(label)}: ${count} check-in${count === 1 ? '' : 's'}</title></rect>
        <text class="trend-value" x="${cx}" y="${Math.max(14, y - 6)}" text-anchor="middle">${count}</text>
        <text class="trend-axis-label" x="${cx}" y="${baselineY + 18}" text-anchor="middle">${escapeHtml(label)}</text>
      </g>`;
    }).join('');
    const peak = months.reduce((best, item) => Number(item.count || 0) > Number(best.count || 0) ? item : best, months[0]);
    const peakCount = Number(peak.count || 0);
    trend.innerHTML = `<div class="trend-chart-scroll"><svg class="trend-chart" viewBox="0 0 ${width} ${chartHeight}" role="img" aria-label="Monthly attendance chart across ${months.length} month${months.length === 1 ? '' : 's'}">${gridLines}${bars}</svg></div>
      <p class="muted small trend-summary">Peak month: ${escapeHtml(formatMonthLabel(peak.month))} (${peakCount} check-in${peakCount === 1 ? '' : 's'}) · ${months.length} active month${months.length === 1 ? '' : 's'}.</p>`;
  }

  function renderAnalyticsError() {
    if (analytics) {
      analytics.innerHTML = `<article class="card stat-card"><span class="field-label">TOTAL EVENTS ATTENDED</span><strong>Unavailable</strong><p>Attendance analytics could not be loaded. Reopen Profile to retry.</p></article>
        <article class="card stat-card"><span class="field-label">TOP CATEGORIES</span><strong>—</strong><p>Could not load categories right now.</p></article>
        <article class="card stat-card"><span class="field-label">FAVOURITE NEIGHBOURHOODS</span><strong>—</strong><p>Could not load neighbourhoods right now.</p></article>`;
    }
    if (trendSubtitle) trendSubtitle.textContent = 'Check-ins per month';
    if (trend) {
      trend.className = 'chart-placeholder';
      trend.setAttribute('role', 'status');
      trend.removeAttribute('aria-label');
      trend.innerHTML = '<span>Monthly attendance could not be loaded. Reopen Profile to retry.</span>';
    }
  }

  async function navigate(next) {
    view = next;
    const token = ++version;
    heatMap?.remove();
    heatMap = null;
    map.replaceChildren(); picks.replaceChildren();
    resetAnalytics();
    const user = getUser();
    if (!user || !['profile','discover'].includes(next)) return;
    if (next === 'discover') {
      picks.textContent = 'Loading recommendations…';
      try {
        const rows = await request('/api/insights/recommendations');
        if (token !== version || getUser() !== user) return;
        picks.innerHTML = rows.length ? rows.map(event => {
          const poster = safeUrl(event.posterUrl);
          return `<article class="event-card"><div class="event-image">${poster?`<img src="${escapeHtml(poster)}" alt="" loading="lazy" width="700" height="438">`:''}<span class="date-chip">${escapeHtml(shortDate(event.startTime))}</span><button type="button" class="bookmark-button" data-bookmark="${Number(event.id)}" data-title="${escapeHtml(event.title)}" aria-pressed="false" aria-label="Save ${escapeHtml(event.title)} to your wishlist">♡</button></div>
            <div class="event-card-body"><span class="event-category">${escapeHtml(event.category)}</span><h3><a class="card-link" href="#event-detail?id=${Number(event.id)}">${escapeHtml(event.title)}</a></h3>
            <p class="event-location">${escapeHtml(event.venueName)} · ${escapeHtml(event.area)}</p><p class="muted small">Based on categories you bookmarked</p>
            <div class="event-card-meta"><span class="event-price"><strong>${escapeHtml(priceText(event.price))}</strong></span>${event.verified?'<span class="trust-badge">✧ Verified</span>':''}</div></div></article>`;
        }).join('') : 'No matching recommendations yet. Save events to your collections to personalise this section.';
        onCardsRendered();
      } catch {
        if (token === version) picks.textContent = 'Recommendations could not be loaded. Reopen Discover to retry.';
      }
      return;
    }
    map.textContent = 'Loading attendance locations…';
    setAnalyticsLoading();
    const wantsAnalytics = Boolean(analytics || trend);
    const [mapResult, analyticsResult] = await Promise.allSettled([
      request('/api/insights/heatmap'),
      wantsAnalytics ? request('/api/insights/analytics') : Promise.resolve(null)
    ]);
    if (token !== version || getUser() !== user) return;
    if (wantsAnalytics) {
      if (analyticsResult.status === 'fulfilled') {
        renderAnalytics(analyticsResult.value);
        renderTrend(analyticsResult.value);
      } else {
        renderAnalyticsError();
      }
    }
    if (mapResult.status === 'fulfilled') await renderMap(mapResult.value, () => token === version && getUser() === user);
    else map.textContent = 'Attendance map could not be loaded. Reopen Profile to retry.';
  }
  return {navigate, sessionChanged:()=>navigate(view), bookmarksChanged:()=>view==='discover' ? navigate(view) : undefined};
}
