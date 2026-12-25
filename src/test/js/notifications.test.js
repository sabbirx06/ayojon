import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

test('index.html and app.js wire follow button, verification badge controls, and real-time notifications', () => {
  const html = readFileSync('src/main/resources/static/index.html', 'utf8');
  const appJs = readFileSync('src/main/resources/static/app.js', 'utf8');
  const notificationsJs = readFileSync('src/main/resources/static/assets/js/notifications.js', 'utf8');
  const adminJs = readFileSync('src/main/resources/static/assets/js/admin.js', 'utf8');
  const eventDetailJs = readFileSync('src/main/resources/static/assets/js/event-detail.js', 'utf8');
  const organizerJs = readFileSync('src/main/resources/static/assets/js/organizer.js', 'utf8');

  assert.match(html, /id="event-follow-btn"/);
  assert.match(html, /id="notifications-modal"/);
  assert.match(html, /id="event-admin-verify-box"/);
  assert.match(html, /id="event-verify-btn"/);
  assert.match(html, /Verify this event\?/);
  assert.match(html, /id="event-verify-yes"/);
  assert.match(html, /id="event-verify-no"/);
  assert.doesNotMatch(html, /id="btn-toggle-verified"/);
  assert.doesNotMatch(html, /id="approve-with-verified-badge"/);
  assert.match(html, /id="organizer-status-field"/);
  assert.match(html, /id="review-form"/);
  assert.match(html, /id="event-reviews-list"/);

  assert.match(appJs, /initNotifications/);
  assert.match(notificationsJs, /\/api\/notifications\/stream/);
  assert.match(notificationsJs, /EventSource/);
  assert.doesNotMatch(adminJs, /\/api\/admin\/events\/.*\/verify/);
  assert.match(eventDetailJs, /\/api\/admin\/events\/.*\/verify/);
  assert.match(eventDetailJs, /setupAdminVerify/);
  assert.match(eventDetailJs, /Not verified/);
  assert.match(eventDetailJs, /\/api\/events\/.*\/follow/);
  assert.match(eventDetailJs, /\/api\/events\/.*\/reviews/);
  assert.match(organizerJs, /\/api\/events\/.*\/details/);
  assert.match(organizerJs, /Not verified/);
});
