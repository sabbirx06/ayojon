package com.ayojon.model;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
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
 * F9 and F8 (Tasnia): all SQL for collections, the wishlist and trending events.
 *
 * The wishlist is a normal collection named "Wishlist". It is created on first use and is private.
 * A saved event that is cancelled later stays in the collection, but is shown as unavailable.
 */
@Repository
public class CollectionRepository {

    public static final String WISHLIST = "Wishlist";
    static final int TRENDING_DAYS = 7;
    /** Any fixed number. Together with the user id it names one database lock. */
    static final int WISHLIST_LOCK = 9_001;

    private final JdbcTemplate jdbc;

    public CollectionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ==================== Collections ====================

    static final String FIND_WISHLIST = """
            SELECT collection_id FROM collection
            WHERE user_id = ? AND collection_name = ?
            ORDER BY collection_id LIMIT 1""";

    /**
     * Makes two requests of the same user wait for each other, until the transaction ends.
     * MANDATORY means: the caller must already have a transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockUser(int userId) {
        jdbc.query("SELECT pg_advisory_xact_lock(?, ?)", row -> null, WISHLIST_LOCK, userId);
    }

    /** The user's wishlist, created if missing. The lock stops two quick ♡ clicks from creating two. */
    @Transactional
    public int wishlistId(int userId) {
        lockUser(userId);

        List<Integer> found = jdbc.query(FIND_WISHLIST,
                (row, rowNumber) -> row.getInt("collection_id"), userId, WISHLIST);
        if (!found.isEmpty()) {
            return found.getFirst();
        }

        String sql = """
                INSERT INTO collection(user_id, collection_name, is_private)
                VALUES (?, ?, TRUE)
                RETURNING collection_id
                """;
        return jdbc.queryForObject(sql, Integer.class, userId, WISHLIST);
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
        String sql = COLLECTION_SELECT + """
                WHERE c.user_id = ?
                ORDER BY (c.collection_name = ?) DESC, LOWER(c.collection_name), c.collection_id
                """;
        return jdbc.query(sql, (row, rowNumber) -> toCollection(row), WISHLIST, userId, WISHLIST);
    }

    /** A collection the user owns, or empty if it doesn't exist or belongs to someone else. */
    public Optional<EventCollection> findOwned(int userId, int collectionId) {
        String sql = COLLECTION_SELECT + "WHERE c.collection_id = ? AND c.user_id = ?";
        return jdbc.query(sql, (row, rowNumber) -> toCollection(row), WISHLIST, collectionId, userId)
                .stream()
                .findFirst();
    }

    /** A collection someone may look at: their own, or another user's public collection. */
    public record Shared(EventCollection collection, String ownerName, boolean owner) {
    }

    public Optional<Shared> findViewable(int viewerId, int collectionId) {
        String sql = COLLECTION_SELECT + "WHERE c.collection_id = ? AND (c.user_id = ? OR c.is_private = FALSE)";
        return jdbc.query(sql,
                        (row, rowNumber) -> new Shared(
                                toCollection(row),
                                row.getString("owner_name"),
                                row.getInt("user_id") == viewerId),
                        WISHLIST, collectionId, viewerId)
                .stream()
                .findFirst();
    }

    public int countByUser(int userId) {
        String sql = "SELECT COUNT(*) FROM collection WHERE user_id = ?";
        return jdbc.queryForObject(sql, Integer.class, userId);
    }

    /** True if another of the user's collections already has this name (ignoring case). */
    public boolean nameTaken(int userId, String name, int exceptCollectionId) {
        String sql = """
                SELECT EXISTS (
                    SELECT 1
                    FROM collection
                    WHERE user_id = ?
                      AND LOWER(collection_name) = LOWER(?)
                      AND collection_id <> ?
                )
                """;
        return jdbc.queryForObject(sql, Boolean.class, userId, name, exceptCollectionId);
    }

    public int create(int userId, String name, boolean isPrivate) {
        String sql = """
                INSERT INTO collection(user_id, collection_name, is_private)
                VALUES (?, ?, ?)
                RETURNING collection_id
                """;
        return jdbc.queryForObject(sql, Integer.class, userId, name, isPrivate);
    }

    /** Renames a collection the user owns. Returns false if nothing was updated. */
    public boolean update(int userId, int collectionId, String name, boolean isPrivate) {
        String sql = "UPDATE collection SET collection_name = ?, is_private = ? "
                + "WHERE collection_id = ? AND user_id = ?";
        int updatedRows = jdbc.update(sql, name, isPrivate, collectionId, userId);
        return updatedRows > 0;
    }

    /** Deletes a collection the user owns; the database also removes its list of saved events. */
    public boolean delete(int userId, int collectionId) {
        String sql = "DELETE FROM collection WHERE collection_id = ? AND user_id = ?";
        int deletedRows = jdbc.update(sql, collectionId, userId);
        return deletedRows > 0;
    }

    // ==================== Saved events ====================

    /** Only events that search and the detail page may show can be saved. */
    public boolean isSaveable(int eventId) {
        String sql = "SELECT EXISTS (SELECT 1 FROM event WHERE event_id = ? AND status = ?)";
        return jdbc.queryForObject(sql, Boolean.class, eventId, EventRepository.PUBLIC_STATUS);
    }

    /** Saving twice is harmless: the second save changes nothing and keeps the first saved_at. */
    public void addEvent(int collectionId, int eventId) {
        String sql = "INSERT INTO collection_event(collection_id, event_id) VALUES (?, ?) ON CONFLICT DO NOTHING";
        jdbc.update(sql, collectionId, eventId);
    }

    public void removeEvent(int collectionId, int eventId) {
        String sql = "DELETE FROM collection_event WHERE collection_id = ? AND event_id = ?";
        jdbc.update(sql, collectionId, eventId);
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
        return jdbc.query(EVENTS_IN, (row, rowNumber) -> toSavedEvent(row), collectionId);
    }

    /** For each saved event id: the ids of the user's collections it is in. The ♡ buttons use this. */
    public Map<Integer, List<Integer>> savedEvents(int userId) {
        String sql = """
                SELECT ce.event_id, ce.collection_id
                FROM collection_event ce
                JOIN collection c ON c.collection_id = ce.collection_id
                WHERE c.user_id = ?
                ORDER BY ce.event_id, ce.collection_id
                """;
        Map<Integer, List<Integer>> saved = new LinkedHashMap<>();
        jdbc.query(sql, (ResultSet row) -> {
            int eventId = row.getInt("event_id");
            saved.putIfAbsent(eventId, new ArrayList<>());
            saved.get(eventId).add(row.getInt("collection_id"));
        }, userId);
        return saved;
    }

    // ==================== Trending (F8) ====================

    // The inner SELECT counts how many different users saved each event in the last 7 days.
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
        jdbc.query(TRENDING, (ResultSet row) -> {
            int rank = ranked.size() + 1;
            ranked.add(new TrendingEvent(rank, row.getInt("weekly_saves"), EventRepository.toSummary(row)));
        }, TRENDING_DAYS, EventRepository.PUBLIC_STATUS, limit);
        return ranked;
    }

    // ==================== Mapping ====================

    static EventCollection toCollection(ResultSet row) throws SQLException {
        int id = row.getInt("collection_id");
        boolean isWishlist = id == row.getInt("wishlist_id");
        return new EventCollection(
                id,
                row.getString("collection_name"),
                row.getBoolean("is_private"),
                isWishlist,
                row.getInt("event_count"));
    }

    static SavedEvent toSavedEvent(ResultSet row) throws SQLException {
        boolean available = EventRepository.PUBLIC_STATUS.equals(row.getString("status"));
        Timestamp savedAt = row.getTimestamp("saved_at");
        return new SavedEvent(
                row.getInt("event_id"),
                row.getString("title"),
                available,
                savedAt == null ? null : savedAt.toLocalDateTime(),
                available ? EventRepository.toSummary(row) : null);
    }
}
