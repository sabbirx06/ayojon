package com.ayojon.model;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** F13 (Nora): finds the published events that go into a calendar file. */
@Repository
public class CalendarRepository {

    static final int MAX_EVENTS = 500;

    // revision = how often the event was changed. Calendar apps use it to replace an older copy.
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
        String sql = SELECT + "WHERE e.event_id = ? AND e.status = ?";
        return jdbc.query(sql, (row, rowNumber) -> toEvent(row), eventId, EventRepository.PUBLIC_STATUS)
                .stream()
                .findFirst();
    }

    /**
     * Upcoming events the user saved, soonest first. collectionId is null for all collections.
     * An event saved in two collections appears only once, because EXISTS does not repeat rows.
     */
    public List<CalendarEvent> findUpcomingSaved(int userId, Integer collectionId) {
        String sql = SELECT + """
                WHERE e.status = ?
                  AND e.end_time >= (now() AT TIME ZONE 'Asia/Dhaka')
                  AND EXISTS (
                      SELECT 1
                      FROM collection_event ce
                      JOIN collection col ON col.collection_id = ce.collection_id
                      WHERE ce.event_id = e.event_id
                        AND col.user_id = ?
                        AND (?::int IS NULL OR col.collection_id = ?)
                  )
                ORDER BY e.start_time, e.event_id
                LIMIT ?
                """;
        return jdbc.query(sql, (row, rowNumber) -> toEvent(row),
                EventRepository.PUBLIC_STATUS, userId, collectionId, collectionId, MAX_EVENTS);
    }

    static CalendarEvent toEvent(ResultSet row) throws SQLException {
        BigDecimal latitude = row.getBigDecimal("latitude");
        BigDecimal longitude = row.getBigDecimal("longitude");
        return new CalendarEvent(
                row.getInt("event_id"),
                row.getString("title"),
                row.getString("description"),
                row.getString("category_name"),
                row.getString("venue_name"),
                row.getString("venue_address"),
                row.getObject("start_time", LocalDateTime.class),
                row.getObject("end_time", LocalDateTime.class),
                row.getBigDecimal("base_price"),
                row.getString("ticket_url"),
                latitude == null ? null : latitude.doubleValue(),
                longitude == null ? null : longitude.doubleValue(),
                row.getInt("revision"));
    }
}
