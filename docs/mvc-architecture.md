# Ayojon MVC architecture

The CSE470 Week 4 MVC slides separate user interaction (Controller), data
handling (Model), and presentation (View). Ayojon uses these responsibilities
with Spring MVC JSON controllers and browser-rendered HTML views.

| Part | Project files | Responsibility |
| --- | --- | --- |
| Model | `model/User.java`, `model/UserRepository.java`, `model/Attendance.java`, `model/AttendanceRepository.java` | Represent account and attendance data and execute parameterized database queries. Password hashes stay out of JSON responses. |
| Model | `model/Event.java`, `model/EventNotEditableException.java`, `model/EventRepository.java` | Organizer and admin view of an event (any status): submission, editing drafts, and review. |
| Model | `model/EventSummary.java`, `model/EventDetails.java`, `model/EventCategory.java`, `model/EventFilter.java`, `model/EventRepository.java` | Public discovery: the parameterized event search (F5) and the published-only event lookup (F6). |
| Model | `model/FollowedEvent.java`, `model/EventFollowRepository.java`, `model/Notification.java`, `model/NotificationRepository.java`, `model/NotificationCreatedEvent.java`, `model/EventChangeNotifier.java` | Event follow subscriptions, time/venue/status diff detection, persisted notifications, and domain events. |
| Model | `model/Review.java`, `model/ReviewSummary.java`, `model/ReviewRepository.java` | Numerical ratings and brief written reviews tied to verified attendance. |
| Model | `model/EventCollection.java`, `model/SavedEvent.java`, `model/TrendingEvent.java`, `model/CollectionRepository.java` | Saved events: wishlists and custom collections (F9) and the weekly trending ranking (F8). |
| Model | `model/PlannedEvent.java`, `model/PlannerOverlap.java`, `model/PlannerSummary.java`, `model/PlannerSchedule.java`, `model/PlannerRepository.java` | User event planner persistence (`itinerary`, `itinerary_item`) and chronological timestamp-overlap detection (F10, F11). |
| Model | `model/CalendarEvent.java`, `model/CalendarExport.java`, `model/CalendarRepository.java` | Calendar export (F13): the published events a user saved, and the pure text formatting of the `.ics` and CSV files. |
| Model | `model/DisputeReason.java`, `model/DisputeRepository.java`, `model/DisputeReport.java` | Dispute reports (F14): the fixed list of reasons, and the parameterized SQL to file, count and list reports. |
| Model | `model/HeatmapPoint.java`, `model/AttendanceAnalytics.java`, `model/InsightsRepository.java` | Personal insights: bookmark-based recommendations, radial attendance heatmap, and personal attendance analytics & monthly trends (F20). |
| Controller | `controller/AuthController.java`, `controller/AttendanceController.java` | Handle authentication and attendance URLs, validate input, call the model, and return response data or HTTP errors. |
| Controller | `controller/EventController.java`, `controller/EventFollowController.java`, `controller/NotificationController.java`, `controller/ReviewController.java`, `controller/PlannerController.java` | Handle `/api/events` search/submissions/live updates, `/api/events/{id}/follow` subscriptions, `/api/events/{id}/reviews` post-attendance reviews, `/api/planner` schedule & overlap checks, and `/api/notifications` + `/stream` SSE push. |
| Controller | `controller/CollectionController.java`, `controller/TrendingController.java` | Handle `/api/collections` URLs (only your own collections can change) and `GET /api/events/trending`. |
| Controller | `controller/CalendarController.java`, `controller/DisputeController.java` | Handle `GET /api/calendar/export` (file download) and `POST /api/disputes`, `GET /api/disputes/mine`. |
| Controller | `controller/InsightsController.java` | Handle `/api/insights/recommendations`, `/api/insights/heatmap`, and `/api/insights/analytics` for the signed-in user. |
| Controller | `controller/AdminController.java` | Handle `/api/admin` URLs for admin review of events, authenticated Verified trust badges, live event status/detail updates, users, and disputes. |
| Controller | `controller/VoucherController.java` | Handle `/api/vouchers` for sponsor vouchers (F4). |
| Controller | `controller/CurrentUser.java`, `controller/ApiErrors.java`, `controller/EventUpdateSupport.java` | Shared helpers: find the signed-in user's id, turn every error into the same `{"message": ...}` answer, and change an event that is already public (F17). |
| View | `resources/static/index.html`, `styles.css`, `assets/js/auth.js`, `assets/js/profile.js`, `assets/js/notifications.js`, `assets/js/planner.js` | Display the interface, submit user actions, manage real-time SSE notifications, render the planner timeline & timestamp collision alerts, and display controller responses. |
| View | `assets/js/calendar-export.js`, `assets/js/disputes.js` | The Planner's Export to Calendar menu, the event page's Add to calendar links, and the Report dialog. |
| View | `assets/js/discover.js`, `assets/js/nearby.js`, `assets/js/event-format.js` | Discover search and filters (F5), nearby events (F1), and shared date and price text. |
| View | `assets/js/event-detail.js`, `assets/js/event-check-in.js`, `assets/js/event-follow.js`, `assets/js/event-planner.js`, `assets/js/event-reviews.js`, `assets/js/event-updates.js`, `assets/js/event-verify.js`, `assets/js/vouchers.js` | The event page (F6), with one file for each feature on it: check-in, follow, planner button, reviews, change history, Verified badge and voucher. |
| View | `assets/js/organizer.js`, `assets/js/admin.js` | The Organizer Hub (F16, F17) and the Admin Panel (F18). |
| View | `app.js`, `assets/js/shared.js`, `assets/js/auth.js` | Page switching, small shared helpers, and the login and signup forms. |
| View | `assets/js/event-card.js`, `assets/js/bookmarks.js`, `assets/js/saved-page.js`, `assets/js/trending.js`, `assets/js/saved.js` | The shared event card with its ♡ button, the Saved page and collection picker (F9), and Trending on the Events page (F8). |
| View | `assets/js/insights.js`, `assets/js/insights-wiring.js`, `assets/js/recommendations.js`, `assets/js/attendance.js`, `assets/js/attendance-places.js`, `assets/js/heat-map.js`, `assets/js/analytics.js`, `assets/js/leaderboard.js` | Leaderboard (F3), Discover recommendations, Profile attendance heat map on a street map (F2, using the vendored Leaflet library), personal attendance analytics cards, and monthly trend chart (F20). |
| Routing and security | Spring MVC annotations, `config/SecurityConfig.java` | Route requests, enforce CSRF, authenticate sessions, and handle login/logout. Authentication reads accounts through the same model repository. |

```mermaid
sequenceDiagram
    actor User
    participant View as Browser HTML/CSS/JS
    participant Controller as AuthController
    participant Model as UserRepository / User
    participant DB as PostgreSQL
    User->>View: Open profile
    View->>Controller: GET /api/auth/me (session cookie)
    Controller->>Model: findByEmail(authenticated email)
    Model->>DB: Parameterized SELECT
    DB-->>Model: Account row
    Model-->>Controller: User
    Controller-->>View: JSON profile (no password hash)
    View-->>User: Render account details
```

Signup follows the same direction: the view submits JSON and a CSRF token,
the controller validates and normalizes input and hashes the password, and
the model inserts the account. Spring Security handles login and logout;
its login lookup uses `UserRepository` rather than its own SQL.

The slides' student example (4.2, pages 10-22) renders an HTML template on
the server. This project deliberately retains browser rendering and its
existing dependencies: the controller returns JSON, and JavaScript updates
the HTML view. It does not use server-side templates. Confirm this rendering
choice with the instructor if the assignment requires that exact example.

The backend implements accounts, attendance check-in, badges/vouchers, event search (F5),
event details (F6), organizer event submission and edit history, admin review,
event following & notifications, post-attendance reviews, saved collections &
trending, calendar export (`.ics`/CSV), dispute reporting, personal insights,
and the personal event planner with overlapping-timestamp detection.

## Event search and details (F5, F6)

| URL (login required) | Returns |
| --- | --- |
| `GET /api/events?q=&categoryId=&city=&from=&until=&price=` | Upcoming published events matching every given filter, soonest first (at most 100). `price` is `free` or `paid`; dates are `YYYY-MM-DD`. |
| `GET /api/events/categories` | All categories, used for the Discover category buttons. |
| `GET /api/events/{id}` | One published event with its organizer, or 404 if it doesn't exist or isn't published. |

**Visibility policy.** Search and the public detail page show only events whose
status is `PUBLISHED` (`EventRepository.PUBLIC_STATUS`). This is an allow-list:
drafts (`DRAFT`) and rejected submissions (the admin's reject sets `CANCELLED`)
can't be found through them, and they answer 404 exactly like a missing event.
Organizers still see all of their own submissions through `GET /api/events/mine`
and edit drafts through `PUT /api/events/{id}`; admins see every event through
`/api/admin/events/...`. Those privileged lookups use `EventRepository.findById`,
which the public pages never call.

```mermaid
sequenceDiagram
    actor User
    participant View as discover.js / event-detail.js
    participant Controller as EventController
    participant Model as EventRepository
    participant DB as PostgreSQL
    User->>View: Type a keyword or change a filter
    View->>Controller: GET /api/events?q=jazz&city=Dhaka&price=free
    Controller->>Controller: Check the filters (400 with a message if invalid)
    Controller->>Model: search(EventFilter)
    Model->>DB: SELECT ... WHERE status = 'PUBLISHED' plus one ? condition per filter
    DB-->>Model: Event rows
    Model-->>Controller: List of EventSummary
    Controller-->>View: JSON events
    View-->>User: Event cards; a click opens #event-detail?id=...
```

The queries read the `event` table as it exists in the database
(`schema.sql`): area, venue, `base_price`, `poster_url` and `is_verified`
are columns of `event`. Posters come from `event.poster_url`, the same column
organizers fill when they submit an event. Event times are stored as Dhaka
local time. The city filter matches the event's area or its venue address,
because Dhaka events often store the neighbourhood (e.g. Gulshan) as the area.

The detail page only lets its newest request change the screen. Navigating
away, or opening a missing or invalid id, cancels the pending request, so a
slow response can't replace a newer page or change another page's title.

## Calendar export (F13) and dispute reports (F14)

| URL (login required) | Returns |
| --- | --- |
| `GET /api/calendar/export?format=ics` or `csv` | A file download of the events you saved (any collection) that have not ended yet, soonest first (at most 500). |
| `GET /api/calendar/export?format=ics&collectionId=5` | Only that collection. Someone else's collection answers 404, like a missing one. |
| `GET /api/calendar/export?format=ics&eventId=12` | One published event (the event page buttons). Drafts and cancelled events answer 404. |
| `POST /api/disputes` `{eventId, reason, details}` (CSRF token) | `201` with `{reportId, status:"PENDING"}`. `reason` is one of `SPAM`, `COUNTERFEIT`, `INACCURATE_VENUE`, `MISLEADING`, `SAFETY`, `OTHER`; `details` is 10 to 1000 characters. |
| `GET /api/disputes/mine` | The signed-in user's own reports with their status, newest first. |

**Calendar files.** `.ics` follows RFC 5545 (CRLF lines folded at 75 octets, escaped text, a stable `UID`
per event and a `SEQUENCE` that grows with each logged change, so importing again updates an event instead of
duplicating it). Times are written as `Asia/Dhaka` local times with a VTIMEZONE block. The CSV uses the columns
Google Calendar's CSV import expects (`Subject, Start Date, Start Time, ...`). Cells that start with `=`, `+`, `-`
or `@` get a leading apostrophe so a spreadsheet never runs them as formulas. Ticket links are written only when
they are plain `http(s)` links. The event page's "Google Calendar" link is built in the browser from the event
(`googleCalendarUrl` in `calendar-export.js`).

**Dispute rules.** The reporter is always the signed-in account. Only a listing people can see can be reported
(published, or cancelled after it was public); drafts and rejected submissions answer 404. Organizers cannot report
their own listing (403). A user may have one open report (PENDING or UNDER_REVIEW) per event (409), enforced by the
`uq_dispute_report_open` unique index in `schema.sql` as well as in the controller, and at most 10 reports per
24 hours (429). Admins see reports in the existing Admin panel, Dispute Reports tab
(`/api/admin/disputes`), where they resolve or dismiss them.

Attendance endpoints:

| Method and URL | Access | Response |
| --- | --- | --- |
| `POST /api/attendance/check-in` with `{"eventId":12}` | Session and CSRF token | Created attendance (`201`), duplicate (`409`), or invalid/missing reference (`400`). |
| `GET /api/attendance/me` | Session | Current user's attendance, newest first. |
| `GET /api/attendance/events/{eventId}/status` | Session | `{"checkedIn":true}` or `false`. |
| `GET /api/attendance/events/{eventId}/count` | Public | `{"eventId":12,"attendanceCount":4}`; zero if no matching attendance exists. |

The controller resolves the user ID from the authenticated account, never from
client input. The repository inserts directly and handles the database's unique
constraint to prevent duplicate check-ins, including concurrent requests. PostgreSQL
generates the attendance ID and timestamp; no table or column changes are needed.
This foundation records self check-ins; it does not yet verify physical attendance.

The event page has the check-in button, and Profile shows the check-in history. Check-in timestamps
from the database are UTC values without an offset; the panel converts them to
`Asia/Dhaka` and labels them BDT. Organizer-entered event times are already local
BDT values and are displayed without shifting them.

No schema migration or new dependency is needed. Existing `/api/auth/*`
URLs, static asset URLs, hash navigation, signup rules, and session security
remain compatible.

Keep `spring.jpa.hibernate.ddl-auto=none` and `spring.sql.init.mode=never` in
your ignored local `application.properties` so startup cannot initialize or
update the live schema. Do not commit datasource credentials.

## Collections, wishlists and trending (F9, F8)

Uses the existing `collection` and `collection_event` tables; no schema change.

| URL (login required) | Does |
| --- | --- |
| `GET /api/collections` | Your collections, wishlist first. Creates the wishlist on first use. |
| `POST /api/collections` `{"name","isPrivate"}` | New collection. 400 for a blank, too long (over 100) or reserved name ("Wishlist"), 409 for a name you already use, at most 50 collections. |
| `GET /api/collections/{id}` | One collection and its events: your own, or someone else's **public** one (read-only). Otherwise 404. |
| `PUT` / `DELETE /api/collections/{id}` | Rename, change privacy, or delete your own collection. The wishlist can't be renamed, made public or deleted. |
| `PUT` / `DELETE /api/collections/{id}/events/{eventId}` | Save an event to, or remove it from, your own collection. |
| `PUT` / `DELETE /api/collections/wishlist/events/{eventId}` | The ♡ Bookmark buttons. |
| `GET /api/collections/saved-events` | Which of your collections each saved event is in (drives the ♡ state and the picker). |
| `GET /api/events/trending` | Top 12 trending events. |

**Rules.**
- The wishlist is your private collection named "Wishlist". Two ♡ clicks at the same moment can't create two of them (a per-user database advisory lock).
- Only published events can be saved (the same `PUBLISHED` allow-list as search). If a saved event is later cancelled or unpublished, it stays in the list as "No longer available" with only its title, so it can still be removed.
- Changing someone else's collection, or opening their private one, answers 404, the same as a missing collection.
- **Trending** ranks upcoming published events by how many *different* people saved them in the last 7 days, in any collection (wishlist or custom, private or public; only the total is shown, never who saved). Saving the same event in two collections counts once. Ties go to the event that starts first. Ended events are left out.

## Street map library and images

- Leaflet 1.9.4 (BSD-2-Clause) is stored unmodified in `static/assets/js/vendor/leaflet/`, taken from the npm package with integrity `sha512-nxS1ynzJOmOlHp+iL3FyWqK89GtNL8U8rvlMOsQdTTssxZwCXh8N2NB3GDQOL+YR3XnWyZAxwQixURb+FA74PA==`. It loads only when Profile has places to show.
- Map images come from OpenStreetMap's public tile server. Keep the attribution visible. That server is for light use, so a busy deployment needs its own tile provider.
- The browser asks OpenStreetMap for the area being viewed, so that service can infer roughly where the user's places are. Event names and account details are not sent.
