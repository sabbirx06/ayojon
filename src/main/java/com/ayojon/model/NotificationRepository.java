package com.ayojon.model;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** F12 (Nawshin): all SQL for the notification table. */
@Repository
public class NotificationRepository {

    private static final int MAX_NOTIFICATIONS = 50;

    private final JdbcTemplate jdbc;

    public NotificationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Notification> findByUserId(int userId) {
        String sql = """
                SELECT n.notification_id, n.user_id, n.event_id, e.title AS event_title,
                       n.message, n.is_read, n.created_at
                FROM notification n
                LEFT JOIN event e ON e.event_id = n.event_id
                WHERE n.user_id = ?
                ORDER BY n.created_at DESC, n.notification_id DESC
                LIMIT ?
                """;
        return jdbc.query(sql,
                (row, rowNumber) -> toNotification(row, row.getString("event_title")),
                userId, MAX_NOTIFICATIONS);
    }

    private static Notification toNotification(ResultSet row, String eventTitle) throws SQLException {
        return new Notification(
                row.getInt("notification_id"),
                row.getInt("user_id"),
                row.getObject("event_id", Integer.class),
                eventTitle,
                row.getString("message"),
                row.getBoolean("is_read"),
                row.getObject("created_at", LocalDateTime.class));
    }

    public int countUnread(int userId) {
        String sql = "SELECT COUNT(*) FROM notification WHERE user_id = ? AND is_read = FALSE";
        return jdbc.queryForObject(sql, Integer.class, userId);
    }

    /** Checks the user id too, so nobody can change another user's notification. False if none was found. */
    public boolean markAsRead(int notificationId, int userId) {
        String sql = "UPDATE notification SET is_read = TRUE WHERE notification_id = ? AND user_id = ?";
        int updatedRows = jdbc.update(sql, notificationId, userId);
        return updatedRows > 0;
    }

    public void markAllAsRead(int userId) {
        jdbc.update("UPDATE notification SET is_read = TRUE WHERE user_id = ? AND is_read = FALSE", userId);
    }

    /** Adds one notification for every follower of the event, and returns the new rows. */
    public List<Notification> createForEventFollowers(int eventId, String eventTitle, String message) {
        String sql = """
                INSERT INTO notification(user_id, event_id, message)
                SELECT ef.user_id, ?, ?
                FROM event_follow ef
                WHERE ef.event_id = ?
                RETURNING notification_id, user_id, event_id, message, is_read, created_at
                """;
        return jdbc.query(sql,
                (row, rowNumber) -> toNotification(row, eventTitle),
                eventId, message, eventId);
    }
}
