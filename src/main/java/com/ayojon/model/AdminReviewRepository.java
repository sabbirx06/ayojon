package com.ayojon.model;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** F18 (Nawshin): the decisions of admins. The note is stored in the column source_url. */
@Repository
public class AdminReviewRepository {

    private final JdbcTemplate jdbc;

    public AdminReviewRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void create(int eventId, int adminId, String decision, String note) {
        String sql = """
                INSERT INTO event_verification(event_id, admin_id, decision, source_url)
                VALUES (?, ?, ?, ?)
                """;
        jdbc.update(sql, eventId, adminId, decision, note);
    }

    public List<AdminReview> findByEventId(int eventId) {
        String sql = """
                SELECT v.verification_id, v.event_id, v.admin_id, u.name AS admin_name,
                       v.decision, v.source_url AS note, v.verified_at
                FROM event_verification v
                JOIN users u ON u.user_id = v.admin_id
                WHERE v.event_id = ?
                ORDER BY v.verified_at DESC
                """;
        return jdbc.query(sql, (row, rowNumber) -> new AdminReview(
                row.getInt("verification_id"),
                row.getInt("event_id"),
                row.getInt("admin_id"),
                row.getString("admin_name"),
                row.getString("decision"),
                row.getString("note"),
                row.getString("verified_at")), eventId);
    }
}
