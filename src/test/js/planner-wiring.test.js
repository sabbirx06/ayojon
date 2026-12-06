import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { timeRange, dayHeading } from '../../main/resources/static/assets/js/event-format.js';

test('index.html, app.js, discover.js, event-detail.js, and planner.js wire planner actions and overlap banner', () => {
  const html = readFileSync('src/main/resources/static/index.html', 'utf8');
  const app = readFileSync('src/main/resources/static/app.js', 'utf8');
  const discover = readFileSync('src/main/resources/static/assets/js/discover.js', 'utf8');
  const detail = readFileSync('src/main/resources/static/assets/js/event-detail.js', 'utf8');
  const planner = readFileSync('src/main/resources/static/assets/js/planner.js', 'utf8');

  assert.match(html, /id="event-planner-btn"[^>]*>Add to Planner<\/button>/);
  assert.match(html, /id="conflict-alert-banner"/);
  assert.match(html, /id="itinerary-timeline"/);

  assert.match(app, /initPlannerView/);
  assert.match(discover, /planner-card-btn/);
  assert.match(discover, /Add to Planner/);
  assert.match(discover, /\/api\/planner\/events\/\$\{eventId\}/);

  assert.match(detail, /setupPlanner/);
  assert.match(detail, /#event-planner-btn/);
  assert.match(detail, /\/api\/planner\/events\/\$\{event\.id\}/);

  assert.match(planner, /\/api\/planner/);
  assert.match(planner, /#conflict-alert-banner/);
  assert.match(planner, /Overlaps with/);
});

test('event-format helpers format Dhaka clock ranges and day headings without timezone shifts', () => {
  assert.equal(timeRange('2026-11-20T15:00:00', '2026-11-20T18:30:00'), '3:00 PM – 6:30 PM');
  assert.equal(timeRange('2026-11-20T22:00:00', '2026-11-21T02:00:00'), '10:00 PM – Nov 21 2:00 AM');
  assert.deepEqual(dayHeading('2026-11-20T15:00:00'), {
    dateKey: '2026-11-20',
    weekday: 'Friday',
    dateText: 'Nov 20, 2026'
  });
});
