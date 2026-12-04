package com.ayojon.model;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Parameterized SQL for event follow subscriptions in {@code event_follow}. */
@Repository
public class EventFollowRepository {
    private final JdbcTemplate jdbc;

    public EventFollowRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isFollowing(int userId, int eventId) {
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM event_follow WHERE user_id = ? AND event_id = ?)",
                Boolean.class, userId, eventId);
        return Boolean.TRUE.equals(exists);
    }

    public int countFollowers(int eventId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM event_follow WHERE event_id = ?",
                Integer.class, eventId);
        return count != null ? count : 0;
    }

    public void follow(int userId, int eventId) {
        if (isFollowing(userId, eventId)) {
            return;
        }
        try {
            jdbc.update("INSERT INTO event_follow(user_id, event_id) VALUES (?, ?)", userId, eventId);
        } catch (DuplicateKeyException ignored) {
            // Concurrent follow request already inserted the row.
        }
    }

    public void unfollow(int userId, int eventId) {
        jdbc.update("DELETE FROM event_follow WHERE user_id = ? AND event_id = ?", userId, eventId);
    }

    public List<FollowedEvent> findFollowedByUserId(int userId) {
        return jdbc.query("""
                SELECT e.event_id, e.title, ec.category_name, e.area, e.venue_name,
                       e.start_time, e.end_time, e.status, e.is_verified, ef.followed_at
                FROM event_follow ef
                JOIN event e ON e.event_id = ef.event_id
                JOIN event_category ec ON ec.category_id = e.category_id
                WHERE ef.user_id = ?
                ORDER BY ef.followed_at DESC, e.start_time ASC
                """, (row, index) -> new FollowedEvent(
                row.getInt("event_id"),
                row.getString("title"),
                row.getString("category_name"),
                row.getString("area"),
                row.getString("venue_name"),
                row.getObject("start_time", LocalDateTime.class),
                row.getObject("end_time", LocalDateTime.class),
                row.getString("status"),
                row.getBoolean("is_verified"),
                row.getObject("followed_at", LocalDateTime.class)), userId);
    }
}
