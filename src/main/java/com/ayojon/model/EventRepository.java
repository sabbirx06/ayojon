package com.ayojon.model;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * All SQL for the event table.
 *
 * Organizers and admins see events in every status. Everyone else sees only PUBLISHED events:
 * a new event is stored as DRAFT and a rejected one as CANCELLED, so neither shows up in search.
 */
@Repository
public class EventRepository {

    /** The only status that search and the event page show. */
    static final String PUBLIC_STATUS = "PUBLISHED";

    static final int MAX_RESULTS = 100;
    private static final double EARTH_RADIUS_KM = 6371;

    private final JdbcTemplate jdbc;

    public EventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ==================== F5 search and F1 nearby ====================

    // Event times are stored in Dhaka time, so "now" must be Dhaka time too.
    static final String SEARCH = """
            SELECT e.event_id, e.title, c.category_name, e.area, e.venue_name, e.start_time, e.end_time,
                   e.base_price, e.poster_url, e.is_verified, e.latitude, e.longitude
            FROM event e
            JOIN event_category c ON c.category_id = e.category_id
            WHERE e.status = ?
              AND e.end_time >= (now() AT TIME ZONE 'Asia/Dhaka')""";

    /**
     * F1: the distance in km from the user to an event (the haversine formula, for points on a globe).
     * Fill the three ? with: latitude, latitude, longitude.
     */
    static final String DISTANCE_KM = """
            (6371 * 2 * ASIN(SQRT(LEAST(1.0,
                POWER(SIN(RADIANS(e.latitude - ?) / 2), 2)
                + COS(RADIANS(?)) * COS(RADIANS(e.latitude))
                  * POWER(SIN(RADIANS(e.longitude - ?) / 2), 2)))))""";

    public List<EventSummary> search(EventFilter filter) {
        Query query = searchQuery(filter);
        return jdbc.query(
                query.sql(),
                (row, rowNumber) -> toSummary(row, filter.lat(), filter.lng()),
                query.args().toArray());
    }

    /** A finished SQL text and the values for its ? marks, in order. */
    record Query(String sql, List<Object> args) {
    }

    /**
     * Starts with SEARCH and adds one AND line for each filter the user chose.
     * Values are never put inside the SQL text. They replace the ? marks, which stops SQL injection.
     */
    static Query searchQuery(EventFilter filter) {
        StringBuilder sql = new StringBuilder(SEARCH);
        List<Object> args = new ArrayList<>();
        args.add(PUBLIC_STATUS);

        if (filter.query() != null) {
            sql.append("\nAND (e.title ILIKE ? OR e.description ILIKE ? OR c.category_name ILIKE ?"
                    + " OR e.venue_name ILIKE ? OR e.area ILIKE ?)");
            String pattern = contains(filter.query());
            args.addAll(List.of(pattern, pattern, pattern, pattern, pattern));
        }

        if (filter.categoryId() != null) {
            sql.append("\nAND e.category_id = ?");
            args.add(filter.categoryId());
        }

        if (filter.city() != null) {
            // The area is often a neighbourhood like Gulshan, but the address still says "Dhaka".
            sql.append("\nAND (e.area ILIKE ? OR e.venue_address ILIKE ?)");
            args.add(escapeLike(filter.city()));
            args.add(contains(filter.city()));
        }

        if (filter.from() != null) {
            sql.append("\nAND e.end_time >= ?");
            args.add(filter.from().atStartOfDay());
        }

        if (filter.until() != null) {
            sql.append("\nAND e.start_time < ?");
            args.add(filter.until().plusDays(1).atStartOfDay());
        }

        if ("free".equals(filter.price())) {
            sql.append("\nAND COALESCE(e.base_price, 0) = 0");
        }
        if ("paid".equals(filter.price())) {
            sql.append("\nAND e.base_price > 0");
        }

        boolean nearby = filter.lat() != null && filter.lng() != null && filter.radiusKm() != null;
        if (nearby) {
            sql.append("\nAND e.latitude IS NOT NULL AND e.longitude IS NOT NULL");
            sql.append("\nAND ").append(DISTANCE_KM).append(" <= ?");
            args.addAll(List.of(filter.lat(), filter.lat(), filter.lng(), filter.radiusKm()));

            // Closest first
            sql.append("\nORDER BY ").append(DISTANCE_KM).append(", e.start_time, e.event_id");
            args.addAll(List.of(filter.lat(), filter.lat(), filter.lng()));
        } else {
            // Soonest first
            sql.append("\nORDER BY e.start_time, e.event_id");
        }

        sql.append("\nLIMIT ").append(MAX_RESULTS);
        return new Query(sql.toString(), args);
    }

    /** Puts % around the text, so ILIKE finds it anywhere: "jazz" becomes "%jazz%". */
    private static String contains(String text) {
        return "%" + escapeLike(text) + "%";
    }

    /** If the user types % or _, they mean the character, not an SQL wildcard. */
    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    static EventSummary toSummary(ResultSet row) throws SQLException {
        return toSummary(row, null, null);
    }

    /** One event card. The distance is filled in only when we know where the user is. */
    static EventSummary toSummary(ResultSet row, Double userLat, Double userLng) throws SQLException {
        Double latitude = toDouble(row, "latitude");
        Double longitude = toDouble(row, "longitude");

        Double distance = null;
        if (userLat != null && userLng != null && latitude != null && longitude != null) {
            double km = haversineKm(userLat, userLng, latitude, longitude);
            distance = Math.round(km * 10) / 10.0; // one decimal, like 3.4
        }

        return new EventSummary(
                row.getInt("event_id"),
                row.getString("title"),
                row.getString("category_name"),
                row.getString("area"),
                row.getString("venue_name"),
                row.getObject("start_time", LocalDateTime.class),
                row.getObject("end_time", LocalDateTime.class),
                row.getBigDecimal("base_price"),
                row.getString("poster_url"),
                row.getBoolean("is_verified"),
                latitude,
                longitude,
                distance);
    }

    /** The same formula as DISTANCE_KM, in Java, for the number shown on the card. */
    static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        double latDifference = Math.toRadians(lat2 - lat1);
        double lngDifference = Math.toRadians(lng2 - lng1);

        double a = Math.pow(Math.sin(latDifference / 2), 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.pow(Math.sin(lngDifference / 2), 2);
        return EARTH_RADIUS_KM * 2 * Math.asin(Math.sqrt(Math.min(1.0, a)));
    }

    /** The categories for the filter list. */
    public List<EventCategory> categories() {
        String sql = "SELECT category_id, category_name FROM event_category ORDER BY category_name";
        return jdbc.query(sql, (row, rowNumber) -> new EventCategory(
                row.getInt("category_id"),
                row.getString("category_name")));
    }

    // ==================== F6 event page ====================

    private static final String DETAILS = """
            SELECT e.event_id, e.title, e.description, c.category_name, e.area, e.venue_name, e.venue_address,
                   e.start_time, e.end_time, e.base_price, e.poster_url, e.ticket_url, e.is_verified,
                   u.name AS organizer_name
            FROM event e
            JOIN event_category c ON c.category_id = e.category_id
            JOIN users u ON u.user_id = e.organizer_id
            """;

    static final String PUBLIC_DETAILS = DETAILS + "WHERE e.event_id = ? AND e.status = ?";

    /**
     * An event that was public and was cancelled later. Events that an admin rejected are also stored
     * as CANCELLED, but they were never public, so NOT EXISTS leaves them out.
     */
    static final String CANCELLED_DETAILS = DETAILS + """
            WHERE e.event_id = ?
              AND e.status = 'CANCELLED'
              AND NOT EXISTS (
                  SELECT 1
                  FROM event_verification v
                  WHERE v.event_id = e.event_id
                    AND v.decision = 'REJECTED'
                    AND COALESCE(v.source_url, '') NOT LIKE '[REVISION]%')""";

    /** Empty unless the event is published. */
    public Optional<EventDetails> findPublicById(int eventId) {
        return jdbc.query(PUBLIC_DETAILS, (row, rowNumber) -> toDetails(row), eventId, PUBLIC_STATUS)
                .stream()
                .findFirst();
    }

    /** F17: a cancelled event can still be opened, with a banner and its change log. */
    public Optional<EventDetails> findCancelledById(int eventId) {
        return jdbc.query(CANCELLED_DETAILS, (row, rowNumber) -> toDetails(row, true), eventId)
                .stream()
                .findFirst();
    }

    static EventDetails toDetails(ResultSet row) throws SQLException {
        return toDetails(row, false);
    }

    static EventDetails toDetails(ResultSet row, boolean cancelled) throws SQLException {
        return new EventDetails(
                row.getInt("event_id"),
                row.getString("title"),
                row.getString("description"),
                row.getString("category_name"),
                row.getString("area"),
                row.getString("venue_name"),
                row.getString("venue_address"),
                row.getObject("start_time", LocalDateTime.class),
                row.getObject("end_time", LocalDateTime.class),
                row.getBigDecimal("base_price"),
                row.getString("poster_url"),
                row.getString("ticket_url"),
                row.getBoolean("is_verified"),
                row.getString("organizer_name"),
                cancelled);
    }

    // ==================== F16 submit an event ====================

    @Transactional
    public void create(int organizerId, String categoryName, String venueName, String venueAddress,
                       String areaName, double latitude, double longitude, String title,
                       String description, Timestamp startTime, Timestamp endTime, String ticketUrl,
                       String posterUrl) {
        int categoryId = findOrCreateCategory(categoryName);

        String sql = """
                INSERT INTO event(organizer_id, category_id, title, description,
                                  area, venue_name, venue_address, latitude, longitude,
                                  start_time, end_time, ticket_url, poster_url, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT')
                """;
        jdbc.update(sql,
                organizerId, categoryId, title, description,
                areaName, venueName, venueAddress, latitude, longitude,
                startTime, endTime, ticketUrl, posterUrl);
    }

    /** Saves the organizer's changes to a draft. The new change log line marks it as resubmitted. */
    @Transactional
    public void update(int eventId, int organizerId, String categoryName, String venueName,
                       String venueAddress, String areaName, double latitude, double longitude,
                       String title, String description, Timestamp startTime, Timestamp endTime,
                       String ticketUrl, String posterUrl) {
        int categoryId = findOrCreateCategory(categoryName);

        String sql = """
                UPDATE event
                SET category_id = ?, title = ?, description = ?,
                    area = ?, venue_name = ?, venue_address = ?, latitude = ?, longitude = ?,
                    start_time = ?, end_time = ?, ticket_url = ?, poster_url = ?
                WHERE event_id = ?
                  AND status = 'DRAFT'
                """;
        int updatedRows = jdbc.update(sql,
                categoryId, title, description,
                areaName, venueName, venueAddress, latitude, longitude,
                startTime, endTime, ticketUrl, posterUrl,
                eventId);

        // No row changed: an admin reviewed the event a moment ago. The error undoes this transaction.
        if (updatedRows == 0) {
            throw new EventNotEditableException(eventId);
        }
        logChange(eventId, organizerId, "Updated event details before approval");
    }

    /** Deletes an event only while it is still a draft. Returns false if an admin reviewed it a moment ago. */
    public boolean deleteDraft(int eventId) {
        return jdbc.update("DELETE FROM event WHERE event_id = ? AND status = 'DRAFT'", eventId) > 0;
    }

    private int findOrCreateCategory(String categoryName) {
        jdbc.update("INSERT INTO event_category(category_name) VALUES (?) ON CONFLICT (category_name) DO NOTHING",
                categoryName);
        return jdbc.queryForObject("SELECT category_id FROM event_category WHERE category_name = ?",
                Integer.class, categoryName);
    }

    // ==================== F17 change an event, and its change log ====================

    @Transactional
    public void updatePublishedDetails(int eventId, int changedBy, String venueName, String venueAddress,
                                       String areaName, double latitude, double longitude,
                                       Timestamp startTime, Timestamp endTime, String status,
                                       String changeDescription) {
        String sql = """
                UPDATE event
                SET venue_name = ?, venue_address = ?, area = ?, latitude = ?, longitude = ?,
                    start_time = ?, end_time = ?, status = ?
                WHERE event_id = ?
                  AND status <> 'DRAFT'
                """;
        int updatedRows = jdbc.update(sql,
                venueName, venueAddress, areaName, latitude, longitude,
                startTime, endTime, status,
                eventId);

        if (updatedRows == 0) {
            throw new EventNotEditableException(eventId);
        }
        logChange(eventId, changedBy, changeDescription);
    }

    private void logChange(int eventId, int changedBy, String description) {
        String sql = "INSERT INTO event_change_log(event_id, changed_by, change_description) VALUES (?, ?, ?)";
        jdbc.update(sql, eventId, changedBy, description);
    }

    /** The public change log, newest first. It starts after the admin approved the event. */
    public List<EventChange> findChanges(int eventId) {
        String sql = """
                SELECT c.change_id, c.change_description, c.changed_at
                FROM event_change_log c
                WHERE c.event_id = ?
                  AND c.changed_at > COALESCE(
                      (SELECT MAX(v.verified_at)
                       FROM event_verification v
                       WHERE v.event_id = c.event_id AND v.decision = 'APPROVED'),
                      'epoch'::timestamp)
                ORDER BY c.changed_at DESC, c.change_id DESC
                """;
        return jdbc.query(sql, (row, rowNumber) -> new EventChange(
                row.getInt("change_id"),
                row.getString("change_description"),
                row.getObject("changed_at", LocalDateTime.class)), eventId);
    }

    // ==================== F18 organizer's list and admin review ====================

    // lr = the last admin review of each event, cl = the last change of each event.
    // If the organizer changed the event after the review, the decision is shown as RESUBMITTED.
    private static final String BASE_SELECT = """
            SELECT e.event_id, e.organizer_id, u.name AS organizer_name,
                   ec.category_name, e.venue_name, e.venue_address, e.area AS area_name,
                   e.latitude, e.longitude, e.is_verified,
                   e.title, e.description,
                   e.start_time, e.end_time,
                   e.ticket_url, e.poster_url, e.status, e.created_at,
                   CASE
                       WHEN cl.last_changed > lr.verified_at THEN 'RESUBMITTED'
                       ELSE lr.decision
                   END AS latest_decision,
                   lr.source_url AS latest_note
            FROM event e
            JOIN users u ON e.organizer_id = u.user_id
            JOIN event_category ec ON e.category_id = ec.category_id
            LEFT JOIN (
                SELECT DISTINCT ON (event_id) event_id, decision, source_url, verified_at
                FROM event_verification
                ORDER BY event_id, verified_at DESC
            ) lr ON lr.event_id = e.event_id
            LEFT JOIN (
                SELECT event_id, MAX(changed_at) AS last_changed
                FROM event_change_log
                GROUP BY event_id
            ) cl ON cl.event_id = e.event_id
            """;

    public List<Event> findByOrganizerId(int organizerId) {
        String sql = BASE_SELECT + "WHERE e.organizer_id = ? ORDER BY e.created_at DESC";
        return jdbc.query(sql, (row, rowNumber) -> toEvent(row), organizerId);
    }

    public List<Event> findPendingReview() {
        String sql = BASE_SELECT + "WHERE e.status = 'DRAFT' ORDER BY e.created_at ASC";
        return jdbc.query(sql, (row, rowNumber) -> toEvent(row));
    }

    public List<Event> findAll() {
        String sql = BASE_SELECT + "ORDER BY e.created_at DESC";
        return jdbc.query(sql, (row, rowNumber) -> toEvent(row));
    }

    /** Finds an event in any status. Public pages must use findPublicById. */
    public Optional<Event> findById(int eventId) {
        String sql = BASE_SELECT + "WHERE e.event_id = ?";
        return jdbc.query(sql, (row, rowNumber) -> toEvent(row), eventId)
                .stream()
                .findFirst();
    }

    /** Who owns this event? Used by F14, because you cannot report your own event. */
    public Optional<Integer> findOrganizerId(int eventId) {
        String sql = "SELECT organizer_id FROM event WHERE event_id = ?";
        return jdbc.query(sql, (row, rowNumber) -> row.getInt("organizer_id"), eventId)
                .stream()
                .findFirst();
    }

    static Event toEvent(ResultSet row) throws SQLException {
        return new Event(
                row.getInt("event_id"),
                row.getInt("organizer_id"),
                row.getString("organizer_name"),
                row.getString("category_name"),
                row.getString("venue_name"),
                row.getString("area_name"),
                row.getString("title"),
                row.getString("description"),
                row.getString("start_time"),
                row.getString("end_time"),
                row.getString("ticket_url"),
                row.getString("status"),
                row.getString("created_at"),
                row.getString("latest_decision"),
                row.getString("latest_note"),
                row.getString("poster_url"),
                row.getString("venue_address"),
                toDouble(row, "latitude"),
                toDouble(row, "longitude"),
                row.getBoolean("is_verified"));
    }

    public void updateStatus(int eventId, String status) {
        jdbc.update("UPDATE event SET status = ? WHERE event_id = ?", status, eventId);
    }

    /** F7: turns the Verified badge on or off. */
    public void updateVerification(int eventId, boolean verified) {
        jdbc.update("UPDATE event SET is_verified = ? WHERE event_id = ?", verified, eventId);
    }

    public int count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM event", Integer.class);
    }

    public int countPending() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM event WHERE status = 'DRAFT'", Integer.class);
    }

    // ==================== Small helper ====================

    /** Reads a number that may be empty (NULL) in the database. */
    private static Double toDouble(ResultSet row, String column) throws SQLException {
        BigDecimal value = row.getBigDecimal(column);
        return value == null ? null : value.doubleValue();
    }
}
