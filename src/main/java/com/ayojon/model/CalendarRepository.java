package com.ayojon.model;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * F2 (Nora): the events that go into a calendar file. Reads the existing event, event_category,
 * collection and collection_event tables; no schema change.
 *
 * - Only published events are exported (EventRepository.PUBLIC_STATUS), the same rule as search
 *   and the public detail page.
 * - "Your events" are the events the user saved in any of their collections (wishlist included),
 *   limited to ones that have not ended yet. Event times are Dhaka local time, so "now" is Dhaka time too.
 */
@Repository
public class CalendarRepository {
    /** A calendar file for a person is a list, not an archive. */
    static final int MAX_EVENTS = 500;

    static final String SELECT = """
            SELECT e.event_id, e.title, e.description, c.category_name, e.venue_name, e.venue_address,
                   e.start_time, e.end_time, e.base_price, e.ticket_url, e.latitude, e.longitude,
                   (SELECT COUNT(*) FROM event_change_log l WHERE l.event_id = e.event_id) AS revision
            FROM event e
            JOIN event_category c ON c.category_id = e.category_id
            """;

    private final JdbcTemplate jdbc;

    public CalendarRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** One published event, past or upcoming. Empty if it is missing or not published. */
    public Optional<CalendarEvent> findPublished(int eventId) {
        return jdbc.query(SELECT + " WHERE e.event_id = ? AND e.status = ?",
                (row, index) -> toEvent(row), eventId, EventRepository.PUBLIC_STATUS).stream().findFirst();
    }

    /**
     * Upcoming published events the user saved, soonest first. With collectionId, only events in that
     * collection (the caller has already checked the user owns it). An event saved in two collections appears once.
     */
    public List<CalendarEvent> findUpcomingSaved(int userId, Integer collectionId) {
        String collectionFilter = collectionId == null ? "" : " AND col.collection_id = ?";
        String sql = SELECT + """
                WHERE e.status = ? AND e.end_time >= (now() AT TIME ZONE 'Asia/Dhaka')
                  AND EXISTS (SELECT 1 FROM collection_event ce
                              JOIN collection col ON col.collection_id = ce.collection_id
                              WHERE ce.event_id = e.event_id AND col.user_id = ?""" + collectionFilter + """
                )
                ORDER BY e.start_time, e.event_id
                LIMIT ?""";
        return collectionId == null
                ? jdbc.query(sql, (row, index) -> toEvent(row), EventRepository.PUBLIC_STATUS, userId, MAX_EVENTS)
                : jdbc.query(sql, (row, index) -> toEvent(row), EventRepository.PUBLIC_STATUS, userId, collectionId, MAX_EVENTS);
    }

    static CalendarEvent toEvent(ResultSet row) throws SQLException {
        BigDecimal la = row.getBigDecimal("latitude"), lo = row.getBigDecimal("longitude");
        return new CalendarEvent(row.getInt("event_id"), row.getString("title"), row.getString("description"),
                row.getString("category_name"), row.getString("venue_name"), row.getString("venue_address"),
                row.getObject("start_time", LocalDateTime.class), row.getObject("end_time", LocalDateTime.class),
                row.getBigDecimal("base_price"), row.getString("ticket_url"),
                la == null ? null : la.doubleValue(), lo == null ? null : lo.doubleValue(),
                row.getInt("revision"));
    }
}
