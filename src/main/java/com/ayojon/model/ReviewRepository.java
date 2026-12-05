package com.ayojon.model;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Parameterized SQL for event ratings and brief reviews in {@code review}. */
@Repository
public class ReviewRepository {
    private static final int MAX_REVIEWS = 100;

    private final JdbcTemplate jdbc;

    public ReviewRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Review> create(int userId, int eventId, int rating, String reviewText, String reviewerName) {
        try {
            return jdbc.query("""
                    INSERT INTO review(user_id, event_id, rating, review_text)
                    VALUES (?, ?, ?, ?)
                    RETURNING review_id, event_id, user_id, rating, review_text, created_at
                    """, (row, index) -> new Review(
                    row.getInt("review_id"),
                    row.getInt("event_id"),
                    row.getInt("user_id"),
                    reviewerName,
                    row.getInt("rating"),
                    row.getString("review_text"),
                    row.getObject("created_at", LocalDateTime.class)),
                    userId, eventId, rating, reviewText).stream().findFirst();
        } catch (DuplicateKeyException exception) {
            return Optional.empty();
        }
    }

    public List<Review> findByEventId(int eventId) {
        return jdbc.query("""
                SELECT r.review_id, r.event_id, r.user_id, u.name AS reviewer_name,
                       r.rating, r.review_text, r.created_at
                FROM review r
                JOIN users u ON u.user_id = r.user_id
                WHERE r.event_id = ?
                ORDER BY r.created_at DESC, r.review_id DESC
                LIMIT ?
                """, (row, index) -> new Review(
                row.getInt("review_id"),
                row.getInt("event_id"),
                row.getInt("user_id"),
                row.getString("reviewer_name"),
                row.getInt("rating"),
                row.getString("review_text"),
                row.getObject("created_at", LocalDateTime.class)),
                eventId, MAX_REVIEWS);
    }

    public boolean hasUserReviewed(int userId, int eventId) {
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM review WHERE user_id = ? AND event_id = ?)",
                Boolean.class, userId, eventId);
        return Boolean.TRUE.equals(exists);
    }
}
