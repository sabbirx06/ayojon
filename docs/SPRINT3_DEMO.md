# Sabbir — Sprint 3 recording checklist

Suggested length: 90–120 seconds. Use an account with existing attendance and saved events; keep credentials and database configuration off-screen.

## Before recording

- Start the integrated application and sign in. Use the same account throughout.
- Ensure at least one **published, non-ended** candidate event exists in a category you can bookmark. Recommendations exclude events already saved or attended. If all events in the database have ended, an empty recommendations section is correct; create a legitimate upcoming event through the organizer workflow rather than changing database dates secretly.
- For the map, use real check-ins at at least two known event locations. Multiple attended events at one location create a stronger heat hotspot.
- Keep another tab ready with the code paths below. Hide `.env`, `application.properties`, terminal credential output, and other private account data.

## Recording sequence and narration

1. **Ownership and scope (10 s)**
   - Show the app and introduce: “My Sprint 3 features are the personal radial attendance map and bookmark-based event recommendations.”
2. **Attendance map (30 s)**
   - Open **Profile → Attendance map**.
   - Show numbered locations and their matching event list.
   - Change the centre event and radius (for example 25 km → 5 km).
   - Explain: “This uses my check-in history, not live crowd density. Heat stays at the actual geographic position; numbered labels can move apart for readability.”
3. **Recommendations (35 s)**
   - Open **Discover**, identify a category, and bookmark an event with ♡.
   - Show that the event now appears in **Saved → Wishlist**.
   - Return to Discover and scroll to **Recommended for you**. Show an unsaved, non-ended event in the same category and open its details.
   - Explain: “The category weights come from distinct saved events. Saving one event in several collections does not count several times. Already saved or attended events are excluded.”
4. **Code and verification (20 s)**
   - Show `InsightsController.java`, then the scoped SQL in `InsightsRepository.java`.
   - Show `insights.js` and `insights-wiring.js` for rendering and session/bookmark lifecycle integration.
   - Show passing frontend tests and `InsightsSqlIntegrationTests`.
5. **Close (5 s)**
   - Explain empty states: “An account without attendance or bookmarks sees an honest empty state; another user's history is never used as a fallback.”

## Code attribution

- Your Sprint 3 files: `InsightsController`, `InsightsRepository`, `HeatmapPoint`, `insights.js`, `insights-wiring.js`, their tests and the map/recommendations mounts/styles.
- Bookmarking, collections and Trending are **Tasnia's Sprint 2 work**. They are the input integration for recommendations, not a feature to claim as your own.
- The PR concurrency fixes are integration maintenance: account-safe bookmark mutation/refresh handling and serialized collection validation/write operations.

## Verification commands

```bash
npm test
mvn -o '-Dtest=!AyojonApplicationTests' test
```

The existing `AyojonApplicationTests` context test is excluded because it uses the configured shared datasource. Isolated SQL regression tests never use that datasource. Do not show isolated fixture screenshots as if they were your real attendance history; label any controlled demo dataset explicitly.
