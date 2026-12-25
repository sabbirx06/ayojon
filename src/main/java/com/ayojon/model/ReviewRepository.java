package com.ayojon.model;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** F15 (Nawshin): all SQL for the review table (star ratings and short reviews). */
@Repository
public class ReviewRepository {

    private static final int MAX_REVIEWS = 100;

    private final JdbcTemplate jdbc;

    public ReviewRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Saves a review. Empty if this user already reviewed the event (the table allows only one). */
    public Optional<Review> create(int userId, int eventId, int rating, String reviewText,
                                   String reviewerName) {
        String sql = """
                INSERT INTO review(user_id, event_id, rating, review_text)
                VALUES (?, ?, ?, ?)
                RETURNING review_id, event_id, user_id, rating, review_text, created_at
                """;
        try {
            return jdbc.query(sql,
                            (row, rowNumber) -> toReview(row, reviewerName),
                            userId, eventId, rating, reviewText)
                    .stream()
                    .findFirst();
        } catch (DuplicateKeyException alreadyReviewed) {
            return Optional.empty();
        }
    }

    /** Newest first. */
    public List<Review> findByEventId(int eventId) {
        String sql = """
                SELECT r.review_id, r.event_id, r.user_id, u.name AS reviewer_name,
                       r.rating, r.review_text, r.created_at
                FROM review r
                JOIN users u ON u.user_id = r.user_id
                WHERE r.event_id = ?
                ORDER BY r.created_at DESC, r.review_id DESC
                LIMIT ?
                """;
        return jdbc.query(sql,
                (row, rowNumber) -> toReview(row, row.getString("reviewer_name")),
                eventId, MAX_REVIEWS);
    }

    private static Review toReview(ResultSet row, String reviewerName) throws SQLException {
        return new Review(
                row.getInt("review_id"),
                row.getInt("event_id"),
                row.getInt("user_id"),
                reviewerName,
                row.getInt("rating"),
                row.getString("review_text"),
                row.getObject("created_at", LocalDateTime.class));
    }

    public boolean hasUserReviewed(int userId, int eventId) {
        String sql = "SELECT EXISTS (SELECT 1 FROM review WHERE user_id = ? AND event_id = ?)";
        return jdbc.queryForObject(sql, Boolean.class, userId, eventId);
    }
}
