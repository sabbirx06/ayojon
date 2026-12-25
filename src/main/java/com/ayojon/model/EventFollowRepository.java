package com.ayojon.model;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** F12 (Nawshin): all SQL for the event_follow table (who follows which event). */
@Repository
public class EventFollowRepository {

    private final JdbcTemplate jdbc;

    public EventFollowRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isFollowing(int userId, int eventId) {
        String sql = "SELECT EXISTS (SELECT 1 FROM event_follow WHERE user_id = ? AND event_id = ?)";
        return jdbc.queryForObject(sql, Boolean.class, userId, eventId);
    }

    public int countFollowers(int eventId) {
        String sql = "SELECT COUNT(*) FROM event_follow WHERE event_id = ?";
        return jdbc.queryForObject(sql, Integer.class, eventId);
    }

    public void follow(int userId, int eventId) {
        if (isFollowing(userId, eventId)) {
            return;
        }
        try {
            jdbc.update("INSERT INTO event_follow(user_id, event_id) VALUES (?, ?)", userId, eventId);
        } catch (DuplicateKeyException ignored) {
            // The user clicked twice very quickly, and the first click already saved it.
        }
    }

    public void unfollow(int userId, int eventId) {
        jdbc.update("DELETE FROM event_follow WHERE user_id = ? AND event_id = ?", userId, eventId);
    }

    public List<FollowedEvent> findFollowedByUserId(int userId) {
        String sql = """
                SELECT e.event_id, e.title, ec.category_name, e.area, e.venue_name,
                       e.start_time, e.end_time, e.status, e.is_verified, ef.followed_at
                FROM event_follow ef
                JOIN event e ON e.event_id = ef.event_id
                JOIN event_category ec ON ec.category_id = e.category_id
                WHERE ef.user_id = ?
                ORDER BY ef.followed_at DESC, e.start_time ASC
                """;
        return jdbc.query(sql, (row, rowNumber) -> toFollowedEvent(row), userId);
    }

    private static FollowedEvent toFollowedEvent(ResultSet row) throws SQLException {
        return new FollowedEvent(
                row.getInt("event_id"),
                row.getString("title"),
                row.getString("category_name"),
                row.getString("area"),
                row.getString("venue_name"),
                row.getObject("start_time", LocalDateTime.class),
                row.getObject("end_time", LocalDateTime.class),
                row.getString("status"),
                row.getBoolean("is_verified"),
                row.getObject("followed_at", LocalDateTime.class));
    }
}
