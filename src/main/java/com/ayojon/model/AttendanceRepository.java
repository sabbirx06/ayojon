package com.ayojon.model;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** F3 (Sabbir): all SQL for the attendance table. Each "?" is filled in safely by JdbcTemplate. */
@Repository
public class AttendanceRepository {

    private final JdbcTemplate jdbc;

    public AttendanceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The few event details that the history list needs. */
    public record EventChoice(int id, String title, String venueName, LocalDateTime startTime) {}

    /** Saves a check-in. Returns an empty Optional if this user already checked in to this event. */
    public Optional<Attendance> recordCheckIn(int userId, int eventId) {
        String sql = """
                INSERT INTO attendance(user_id, event_id)
                VALUES (?, ?)
                RETURNING attendance_id, user_id, event_id, checked_in_at
                """;
        try {
            List<Attendance> saved = jdbc.query(sql, this::toAttendance, userId, eventId);
            return saved.stream().findFirst();
        } catch (DuplicateKeyException exception) {
            // The table allows each (user, event) pair only once.
            return Optional.empty();
        }
    }

    public boolean isUserCheckedIn(int userId, int eventId) {
        String sql = """
                SELECT EXISTS (
                    SELECT 1
                    FROM attendance
                    WHERE user_id = ? AND event_id = ?
                )
                """;
        return jdbc.queryForObject(sql, Boolean.class, userId, eventId);
    }

    public int countByEventId(int eventId) {
        String sql = "SELECT COUNT(*) FROM attendance WHERE event_id = ?";
        return jdbc.queryForObject(sql, Integer.class, eventId);
    }

    /** One user's check-ins, newest first. */
    public List<Attendance> findByUserId(int userId) {
        String sql = """
                SELECT attendance_id, user_id, event_id, checked_in_at
                FROM attendance
                WHERE user_id = ?
                ORDER BY checked_in_at DESC
                """;
        return jdbc.query(sql, this::toAttendance, userId);
    }

    public List<EventChoice> findPublishedEvents() {
        String sql = """
                SELECT event_id, title, venue_name, start_time
                FROM event
                WHERE status = ?
                ORDER BY start_time DESC, event_id DESC
                """;
        return jdbc.query(sql, this::toEventChoice, "PUBLISHED");
    }

    // ==================== Turning one database row into one Java object ====================

    private Attendance toAttendance(ResultSet row, int rowNumber) throws SQLException {
        return new Attendance(
                row.getInt("attendance_id"),
                row.getInt("user_id"),
                row.getInt("event_id"),
                row.getObject("checked_in_at", LocalDateTime.class));
    }

    private EventChoice toEventChoice(ResultSet row, int rowNumber) throws SQLException {
        return new EventChoice(
                row.getInt("event_id"),
                row.getString("title"),
                row.getString("venue_name"),
                row.getObject("start_time", LocalDateTime.class));
    }
}
