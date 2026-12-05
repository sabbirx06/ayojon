package com.ayojon.model;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Parameterized SQL for persisted user notifications in {@code notification}. */
@Repository
public class NotificationRepository {
    private static final int MAX_NOTIFICATIONS = 50;

    private final JdbcTemplate jdbc;

    public NotificationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Notification> findByUserId(int userId) {
        return jdbc.query("""
                SELECT n.notification_id, n.user_id, n.event_id, e.title AS event_title,
                       n.message, n.is_read, n.created_at
                FROM notification n
                LEFT JOIN event e ON e.event_id = n.event_id
                WHERE n.user_id = ?
                ORDER BY n.created_at DESC, n.notification_id DESC
                LIMIT ?
                """, (row, index) -> new Notification(
                row.getInt("notification_id"),
                row.getInt("user_id"),
                row.getObject("event_id", Integer.class),
                row.getString("event_title"),
                row.getString("message"),
                row.getBoolean("is_read"),
                row.getObject("created_at", LocalDateTime.class)), userId, MAX_NOTIFICATIONS);
    }

    public int countUnread(int userId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE user_id = ? AND is_read = FALSE",
                Integer.class, userId);
        return count != null ? count : 0;
    }

    public boolean markAsRead(int notificationId, int userId) {
        int updated = jdbc.update(
                "UPDATE notification SET is_read = TRUE WHERE notification_id = ? AND user_id = ?",
                notificationId, userId);
        return updated > 0;
    }

    public void markAllAsRead(int userId) {
        jdbc.update("UPDATE notification SET is_read = TRUE WHERE user_id = ? AND is_read = FALSE", userId);
    }

    /** Creates one notification per user following {@code eventId} and returns the created rows. */
    public List<Notification> createForEventFollowers(int eventId, String eventTitle, String message) {
        return jdbc.query("""
                INSERT INTO notification(user_id, event_id, message)
                SELECT ef.user_id, ?, ?
                FROM event_follow ef
                WHERE ef.event_id = ?
                RETURNING notification_id, user_id, event_id, message, is_read, created_at
                """, (row, index) -> new Notification(
                row.getInt("notification_id"),
                row.getInt("user_id"),
                row.getObject("event_id", Integer.class),
                eventTitle,
                row.getString("message"),
                row.getBoolean("is_read"),
                row.getObject("created_at", LocalDateTime.class)), eventId, message, eventId);
    }
}
