/* Turns dates, prices and links into text for the page. Used by many features. */

// ==================== Dates ====================

// The server sends Dhaka times without a time zone, for example "2026-11-20T15:00:00".
// Reading and showing them as UTC keeps the clock time the same on every computer.
function format(value, options) {
  return new Date(`${value}Z`).toLocaleString('en-US', { timeZone: 'UTC', ...options });
}

function clockTime(value) {
  return format(value, { hour: 'numeric', minute: '2-digit' });
}

function isSameDay(start, end) {
  return start.slice(0, 10) === end.slice(0, 10);
}

/** For the chip on a card: "NOV 20 · 3:00 PM" */
export function shortDate(value) {
  const day = format(value, { month: 'short', day: 'numeric' }).toUpperCase();
  return `${day} · ${clockTime(value)}`;
}

/** For the event page: "Fri, Nov 20, 2026 · 3:00 PM – 9:00 PM" */
export function schedule(start, end) {
  const startDay = format(start, {
    weekday: 'short',
    month: 'short',
    day: 'numeric',
    year: 'numeric',
  });
  const startText = `${startDay} · ${clockTime(start)}`;
  if (isSameDay(start, end)) return `${startText} – ${clockTime(end)}`;

  const endDay = format(end, { weekday: 'short', month: 'short', day: 'numeric' });
  return `${startText} – ${endDay} · ${clockTime(end)}`;
}

/** For the planner: "3:00 PM – 6:00 PM". The end day is added if it is another day. */
export function timeRange(start, end) {
  if (!start || !end) return '';
  if (isSameDay(start, end)) return `${clockTime(start)} – ${clockTime(end)}`;

  const endDay = format(end, { month: 'short', day: 'numeric' });
  return `${clockTime(start)} – ${endDay} ${clockTime(end)}`;
}

/** For the heading of a planner day. dateKey is the same for all events on that day. */
export function dayHeading(value) {
  if (!value) return { dateKey: 'unscheduled', weekday: 'Unscheduled', dateText: '' };
  return {
    dateKey: value.slice(0, 10),
    weekday: format(value, { weekday: 'long' }),
    dateText: format(value, { month: 'short', day: 'numeric', year: 'numeric' }),
  };
}

// ==================== Prices and links ====================

/** "Free" or "৳1,200" */
export function priceText(price) {
  const amount = Number(price || 0);
  return amount === 0 ? 'Free' : `৳${amount.toLocaleString('en-BD')}`;
}

/** Organizers type the links, so only http and https links are used. Anything else gives null. */
export function safeUrl(url) {
  try {
    const link = new URL(url);
    const isWebLink = link.protocol === 'http:' || link.protocol === 'https:';
    return isWebLink ? link.href : null;
  } catch {
    return null;
  }
}
