package com.ayojon.model;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** F14 (Nora): all SQL for the dispute_report table. */
@Repository
public class DisputeRepository {

    /** A report that an admin has not closed yet. */
    static final String OPEN_STATUSES = "('PENDING', 'UNDER_REVIEW')";

    private static final String SELECT = """
            SELECT dr.report_id, dr.reporter_id, u.name AS reporter_name,
                   dr.event_id, e.title AS event_title,
                   COALESCE(dr.reason_category, 'Other') AS reason, dr.details,
                   dr.status, dr.created_at
            FROM dispute_report dr
            LEFT JOIN users u ON dr.reporter_id = u.user_id
            LEFT JOIN event e ON dr.event_id = e.event_id
            """;

    private final JdbcTemplate jdbc;

    public DisputeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<DisputeReport> findAll() {
        String sql = SELECT + "ORDER BY dr.created_at DESC";
        return jdbc.query(sql, (row, rowNumber) -> toReport(row));
    }

    private static DisputeReport toReport(ResultSet row) throws SQLException {
        return new DisputeReport(
                row.getInt("report_id"),
                row.getInt("reporter_id"),
                row.getString("reporter_name"),
                row.getInt("event_id"),
                row.getString("event_title"),
                row.getString("reason"),
                row.getString("details"),
                row.getString("status"),
                row.getString("created_at"));
    }

    public int countPending() {
        try {
            Integer count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dispute_report WHERE status IN " + OPEN_STATUSES, Integer.class);
            return count != null ? count : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    public void updateStatus(int reportId, String status) {
        jdbc.update("UPDATE dispute_report SET status = ? WHERE report_id = ?", status, reportId);
    }

    // ==================== F14: user reports (Nora) ====================

    /** Files a new report with status PENDING (the column default) and returns its id. */
    public int create(int reporterId, int eventId, String reasonLabel, String details) {
        String sql = """
                INSERT INTO dispute_report(reporter_id, event_id, reason_category, details)
                VALUES (?, ?, ?, ?)
                RETURNING report_id
                """;
        return jdbc.queryForObject(sql, Integer.class, reporterId, eventId, reasonLabel, details);
    }

    /** True if this user already has a report on this event that an admin has not closed yet. */
    public boolean hasOpenReport(int reporterId, int eventId) {
        String sql = "SELECT EXISTS (SELECT 1 FROM dispute_report "
                + "WHERE reporter_id = ? AND event_id = ? AND status IN " + OPEN_STATUSES + ")";
        return jdbc.queryForObject(sql, Boolean.class, reporterId, eventId);
    }

    /** How many reports this user sent in the last few hours. Used for the daily limit. */
    public int countSince(int reporterId, int hours) {
        String sql = """
                SELECT COUNT(*)
                FROM dispute_report
                WHERE reporter_id = ?
                  AND created_at >= LOCALTIMESTAMP - make_interval(hours => ?)
                """;
        return jdbc.queryForObject(sql, Integer.class, reporterId, hours);
    }

    /** The user's own reports, newest first, so they can follow what happened to them. */
    public List<DisputeReport> findByReporter(int reporterId) {
        String sql = SELECT + "WHERE dr.reporter_id = ? ORDER BY dr.created_at DESC, dr.report_id DESC";
        return jdbc.query(sql, (row, rowNumber) -> toReport(row), reporterId);
    }
}
