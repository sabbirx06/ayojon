# Sabbir — Sprint 3: personal radial attendance map and recommendations

Branch: `feature/heatmap-recommendations` (started from `7245bdd`). No shared schema changes.

## Features and ownership

- **Profile → Attendance map:** uses only the signed-in account's real check-ins. Check-ins are grouped by place and drawn as radial colour gradients (blue, yellow, red) on a street map; overlapping glows add up. Zoom, drag, select a numbered spot, or choose a place in the list beside the map. The list still works if the map or its images cannot load. This is personal history, **not live crowd density**, and does not request GPS permission.
- **Discover → Recommended for you:** derives category preferences from the current account's distinct saved collection events. One event saved in several collections counts once. Categories with more distinct saves rank higher; ties use event start time and ID. Returns at most 12 published, non-ended events; already-saved and already-attended events are excluded. Event times are compared in Asia/Dhaka, matching the existing event model.
- Loading, empty, and unavailable states are explicit. Reopening the view reloads the data. Route/session changes invalidate pending responses and clear the personal content.
- The pre-existing orphaned Nearby preview HTML and its extra closing section were removed because they placed recommendations outside the Discover routed view. The working Nearby feature and its controls are unchanged.

## Integration contracts

Both endpoints require a session; user identity comes from its principal, never a client-supplied user ID.

- `GET /api/insights/heatmap`: array of `{eventId, title, area, latitude, longitude, checkInCount}`.
- `GET /api/insights/recommendations`: array of existing `EventSummary` objects.
- Anonymous or deleted-account session: HTTP 401. Database failure: generic HTTP 503, without SQL/host details.
- SQL remains in `InsightsRepository`, HTTP coordination in `InsightsController`, rendering in `insights.js`, and app lifecycle wiring in `insights-wiring.js`.

### Street map library and images

- Leaflet 1.9.4 (BSD-2-Clause) is stored unmodified in `static/assets/js/vendor/leaflet/`, taken from the npm package with integrity `sha512-nxS1ynzJOmOlHp+iL3FyWqK89GtNL8U8rvlMOsQdTTssxZwCXh8N2NB3GDQOL+YR3XnWyZAxwQixURb+FA74PA==`. It loads only when Profile has places to show.
- Map images come from OpenStreetMap's public tile server. Keep the attribution visible. That server is for light use, so a busy deployment needs its own tile provider.
- The browser asks OpenStreetMap for the area being viewed, so that service can infer roughly where the user's places are. Event names and account details are not sent.

### Existing dependency, not implemented here

Collection/bookmark saving is Tasnia's Sprint 2 feature, supplied by PR #19. The integrated branch includes that flow plus the reviewed concurrency fixes; this feature reads its `collection` and `collection_event` records without changing the schema. Use the real ♡ buttons to save events, then reopen Discover (or wait for the automatic refresh) to see eligible same-category recommendations. Accounts without saved data correctly receive an empty array. No fake recommendation cards or production seed data were added.

The separate profile analytics and monthly chart scaffolds are not part of these two assigned features.

## Repeatable tests

From the repository root, using Maven or the cached Maven executable if the wrapper is unavailable:

```bash
npm test
mvn -o '-Dtest=!AyojonApplicationTests' test
git -c core.whitespace=cr-at-eol diff --check
```

H2 `2.3.232` is a test-scope dependency; the first Maven run needs network access to resolve it, then offline runs work. `InsightsSqlIntegrationTests` creates a fresh in-memory H2 database in PostgreSQL compatibility mode per test, uses the production table DDL and executes the actual repository SQL. It checks per-user isolation, empty history, invalid coordinates, category weighting, bookmark deduplication, candidate exclusions, deterministic ordering and the result limit. It never loads the configured datasource. The compatibility engine does **not** replace final validation on PostgreSQL.

`AyojonApplicationTests` is deliberately excluded from this command because its existing `@SpringBootTest` loads the configured shared datasource. Do not run that shared-database test without authorization.

Additional verification during implementation: booted the actual Spring app on loopback port 18083 using an isolated in-memory H2 fixture, authenticated a local fixture account through the real CSRF/login/session flow, verified anonymous 401s and both new endpoints over HTTP, then used Chromium to navigate Profile → Discover → recommended event detail. Verified radius interaction, rendered event link, no captured JS errors, and no horizontal overflow at 390px or desktop width. This used clearly isolated fixture data, not the shared PostgreSQL database. The existing event-detail audit-trail request uses PostgreSQL's `'epoch'::timestamp`, which H2 cannot parse; its failure in this fixture is unrelated to the new insights endpoints. The event-detail navigation/title passed, but this was not a full regression test of every feature on that page.

Final integration was also exercised on a **real isolated PostgreSQL 17.12** instance on loopback port 18543, with the actual Spring app on port 18083. Real HTTP tests verified session login, bookmark → same-category recommendation, exclusion of saved/attended/expired/pending events, empty states after removing bookmarks, and personal heatmap events. Concurrent collection requests produced one success plus one conflict for duplicate creates/renames, and one success plus one rejection at the collection cap; the final count was 50. Another user's private collection returned 404. Chromium verified the real ♡ button updated recommendations automatically and the map radius worked without captured JS errors. All data in this environment is explicitly labelled QA fixture data; the shared datasource was not used for test writes.

## Demo after integration

1. Use an account with actual check-ins; open Profile, locate Attendance map, zoom or drag it, and choose a place in the list.
2. Save two events in the same category through the team's collection feature; leave another published upcoming event in that category unsaved.
3. Reopen Discover, show the personalized card and its category explanation, and follow its event-detail link.
4. Show that a new account with no saves/check-ins gets honest empty states rather than someone else's data.
