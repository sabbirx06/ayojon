package com.ayojon.model;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * All SQL for saved events: collections and wishlists (F9) and trending events (F8).
 * Uses the existing collection and collection_event tables; no schema change.
 *
 * - The wishlist is the user's collection named WISHLIST (the oldest one, if there were ever two).
 *   It is created on first use and is always private. Custom collections can't use that name.
 * - Only published events can be saved. If a saved event later stops being published
 *   (e.g. cancelled), it stays in the collection but is shown as unavailable.
 * - Trending counts how many different users saved an event in the last 7 days, in any
 *   collection (wishlist or custom, private or public). Only the count is shown, never who saved.
 */
@Repository
public class CollectionRepository {
    public static final String WISHLIST = "Wishlist";
    static final int TRENDING_DAYS = 7;
    /** First key of pg_advisory_xact_lock(int, int); the second key is the user id. */
    static final int WISHLIST_LOCK = 9_001;

    private final JdbcTemplate jdbc;

    public CollectionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------- collections

    static final String FIND_WISHLIST = """
            SELECT collection_id FROM collection
            WHERE user_id = ? AND collection_name = ?
            ORDER BY collection_id LIMIT 1""";

    /**
     * Serializes a user's collection checks and writes until the caller's transaction ends.
     * MANDATORY rejects external calls without a transaction rather than releasing the lock early.
     * JdbcTemplate uses the same datasource-bound connection as the controller transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockUser(int userId) {
        jdbc.query("SELECT pg_advisory_xact_lock(?, ?)", row -> null, WISHLIST_LOCK, userId);
    }

    /**
     * The user's wishlist id, created if missing. Call it from outside this class (the controller
     * does) so @Transactional applies: the advisory lock then makes two requests at the same moment
     * (e.g. two ♡ clicks) wait for each other, so they can't both create a wishlist.
     */
    @Transactional
    public int wishlistId(int userId) {
        lockUser(userId); // self-call is safe: wishlistId already opened/joined the transaction
        return jdbc.query(FIND_WISHLIST, (row, index) -> row.getInt(1), userId, WISHLIST).stream().findFirst()
                .orElseGet(() -> jdbc.queryForObject(
                        "INSERT INTO collection(user_id, collection_name, is_private) VALUES (?, ?, TRUE) RETURNING collection_id",
                        Integer.class, userId, WISHLIST));
    }

    // wishlist_id: the owner's wishlist, so each row knows whether it is the wishlist.
    static final String COLLECTION_SELECT = """
            SELECT c.collection_id, c.collection_name, c.is_private, c.user_id, u.name AS owner_name,
                   (SELECT COUNT(*) FROM collection_event ce WHERE ce.collection_id = c.collection_id) AS event_count,
                   (SELECT MIN(w.collection_id) FROM collection w
                    WHERE w.user_id = c.user_id AND w.collection_name = ?) AS wishlist_id
            FROM collection c JOIN users u ON u.user_id = c.user_id
            """;

    /** The wishlist first, then custom collections by name. */
    public List<EventCollection> findByUser(int userId) {
        return jdbc.query(COLLECTION_SELECT + """
                WHERE c.user_id = ?
                ORDER BY (c.collection_name = ?) DESC, LOWER(c.collection_name), c.collection_id""",
                (row, index) -> toCollection(row), WISHLIST, userId, WISHLIST);
    }

    /** A collection the user owns, or empty if it doesn't exist or belongs to someone else. */
    public Optional<EventCollection> findOwned(int userId, int collectionId) {
        return jdbc.query(COLLECTION_SELECT + " WHERE c.collection_id = ? AND c.user_id = ?",
                (row, index) -> toCollection(row), WISHLIST, collectionId, userId).stream().findFirst();
    }

    /** A collection someone may look at: their own, or another user's public collection. */
    public record Shared(EventCollection collection, String ownerName, boolean owner) {}

    public Optional<Shared> findViewable(int viewerId, int collectionId) {
        return jdbc.query(COLLECTION_SELECT + " WHERE c.collection_id = ? AND (c.user_id = ? OR c.is_private = FALSE)",
                (row, index) -> new Shared(toCollection(row), row.getString("owner_name"), row.getInt("user_id") == viewerId),
                WISHLIST, collectionId, viewerId).stream().findFirst();
    }

    public int countByUser(int userId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM collection WHERE user_id = ?", Integer.class, userId);
        return count == null ? 0 : count;
    }

    /** True if another of the user's collections already has this name (ignoring case). */
    public boolean nameTaken(int userId, String name, int exceptCollectionId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM collection
                               WHERE user_id = ? AND LOWER(collection_name) = LOWER(?) AND collection_id <> ?)""",
                Boolean.class, userId, name, exceptCollectionId));
    }

    public int create(int userId, String name, boolean isPrivate) {
        return jdbc.queryForObject(
                "INSERT INTO collection(user_id, collection_name, is_private) VALUES (?, ?, ?) RETURNING collection_id",
                Integer.class, userId, name, isPrivate);
    }

    /** Renames a collection the user owns. Returns false if nothing was updated. */
    public boolean update(int userId, int collectionId, String name, boolean isPrivate) {
        return jdbc.update("UPDATE collection SET collection_name = ?, is_private = ? WHERE collection_id = ? AND user_id = ?",
                name, isPrivate, collectionId, userId) > 0;
    }

    /** Deletes a collection the user owns; its saved-event rows go with it (ON DELETE CASCADE). */
    public boolean delete(int userId, int collectionId) {
        return jdbc.update("DELETE FROM collection WHERE collection_id = ? AND user_id = ?", collectionId, userId) > 0;
    }

    // ---------------------------------------------------------------- saved events

    /** Only events that search and the detail page may show can be saved. */
    public boolean isSaveable(int eventId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM event WHERE event_id = ? AND status = ?)",
                Boolean.class, eventId, EventRepository.PUBLIC_STATUS));
    }

    /** Saving twice is harmless: the second save changes nothing and keeps the first saved_at. */
    public void addEvent(int collectionId, int eventId) {
        jdbc.update("INSERT INTO collection_event(collection_id, event_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
                collectionId, eventId);
    }

    public void removeEvent(int collectionId, int eventId) {
        jdbc.update("DELETE FROM collection_event WHERE collection_id = ? AND event_id = ?", collectionId, eventId);
    }

    // Every column EventRepository.toSummary reads, including latitude/longitude for nearby events (F1).
    static final String EVENTS_IN = """
            SELECT e.event_id, e.title, c.category_name, e.area, e.venue_name, e.start_time, e.end_time,
                   e.base_price, e.poster_url, e.is_verified, e.latitude, e.longitude, e.status, ce.saved_at
            FROM collection_event ce
            JOIN event e ON e.event_id = ce.event_id
            JOIN event_category c ON c.category_id = e.category_id
            WHERE ce.collection_id = ?
            ORDER BY ce.saved_at DESC, e.event_id""";

    /** Newest saves first. */
    public List<SavedEvent> eventsIn(int collectionId) {
        return jdbc.query(EVENTS_IN, (row, index) -> toSavedEvent(row), collectionId);
    }

    /** Which of the user's collections each saved event is in; drives the ♡ buttons and the picker. */
    public Map<Integer, List<Integer>> savedEvents(int userId) {
        Map<Integer, List<Integer>> saved = new LinkedHashMap<>();
        jdbc.query("""
                SELECT ce.event_id, ce.collection_id
                FROM collection_event ce JOIN collection c ON c.collection_id = ce.collection_id
                WHERE c.user_id = ?
                ORDER BY ce.event_id, ce.collection_id""",
                row -> { saved.computeIfAbsent(row.getInt("event_id"), id -> new ArrayList<>()).add(row.getInt("collection_id")); },
                userId);
        return saved;
    }

    /**
     * The ids of every event the user has saved in any collection, newest first. Meant for other
     * features that build on bookmarks (e.g. F19 recommendations), so they don't need their own SQL.
     */
    public List<Integer> findSavedEventIds(int userId) {
        return jdbc.query("""
                SELECT ce.event_id
                FROM collection_event ce JOIN collection c ON c.collection_id = ce.collection_id
                WHERE c.user_id = ?
                GROUP BY ce.event_id
                ORDER BY MAX(ce.saved_at) DESC, ce.event_id""",
                (row, index) -> row.getInt(1), userId);
    }

    // ---------------------------------------------------------------- trending (F8)

    // saved_at is filled by the column default (CURRENT_TIMESTAMP in the session time zone), so the
    // 7-day window is measured with LOCALTIMESTAMP in that same time zone.
    static final String TRENDING = """
            SELECT e.event_id, e.title, c.category_name, e.area, e.venue_name, e.start_time, e.end_time,
                   e.base_price, e.poster_url, e.is_verified, e.latitude, e.longitude, s.weekly_saves
            FROM (
                SELECT ce.event_id, COUNT(DISTINCT col.user_id) AS weekly_saves
                FROM collection_event ce
                JOIN collection col ON col.collection_id = ce.collection_id
                WHERE ce.saved_at >= LOCALTIMESTAMP - make_interval(days => ?)
                GROUP BY ce.event_id
            ) s
            JOIN event e ON e.event_id = s.event_id
            JOIN event_category c ON c.category_id = e.category_id
            WHERE e.status = ? AND e.end_time >= (now() AT TIME ZONE 'Asia/Dhaka')
            ORDER BY s.weekly_saves DESC, e.start_time, e.event_id
            LIMIT ?""";

    /** Most-saved upcoming published events this week; ties go to the event that starts first. */
    public List<TrendingEvent> trending(int limit) {
        List<TrendingEvent> ranked = new ArrayList<>();
        jdbc.query(TRENDING, row -> {
            ranked.add(new TrendingEvent(ranked.size() + 1, row.getInt("weekly_saves"), EventRepository.toSummary(row)));
        }, TRENDING_DAYS, EventRepository.PUBLIC_STATUS, limit);
        return ranked;
    }

    // ---------------------------------------------------------------- mapping

    static EventCollection toCollection(ResultSet row) throws SQLException {
        int id = row.getInt("collection_id");
        return new EventCollection(id, row.getString("collection_name"), row.getBoolean("is_private"),
                id == row.getInt("wishlist_id"), row.getInt("event_count"));
    }

    static SavedEvent toSavedEvent(ResultSet row) throws SQLException {
        boolean available = EventRepository.PUBLIC_STATUS.equals(row.getString("status"));
        Timestamp savedAt = row.getTimestamp("saved_at");
        LocalDateTime saved = savedAt == null ? null : savedAt.toLocalDateTime();
        return new SavedEvent(row.getInt("event_id"), row.getString("title"), available, saved,
                available ? EventRepository.toSummary(row) : null);
    }
}
