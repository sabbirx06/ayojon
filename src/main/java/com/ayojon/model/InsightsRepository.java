package com.ayojon.model;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Read-only insight queries against the flat event/collection/attendance schema. */
@Repository
public class InsightsRepository {
    private final JdbcTemplate jdbc;

    public InsightsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Count distinct saved events, not collection memberships, when weighting each category. */
    public List<EventSummary> recommendationsForUser(int userId) {
        return jdbc.query("""
                WITH saved_events AS (
                    SELECT DISTINCT ce.event_id
                    FROM collection_event ce JOIN collection c ON c.collection_id = ce.collection_id
                    WHERE c.user_id = ?
                ), category_affinity AS (
                    SELECT saved.category_id, COUNT(*) AS save_count
                    FROM saved_events s JOIN event saved ON saved.event_id = s.event_id
                    GROUP BY saved.category_id
                )
                SELECT e.event_id, e.title, ec.category_name, e.area, e.venue_name, e.start_time, e.end_time,
                       e.base_price, e.poster_url, e.is_verified, e.latitude, e.longitude
                FROM event e
                JOIN event_category ec ON ec.category_id = e.category_id
                JOIN category_affinity affinity ON affinity.category_id = e.category_id
                WHERE e.status = ? AND e.end_time >= (now() AT TIME ZONE 'Asia/Dhaka')
                  AND NOT EXISTS (SELECT 1 FROM saved_events s WHERE s.event_id = e.event_id)
                  AND NOT EXISTS (SELECT 1 FROM attendance a WHERE a.user_id = ? AND a.event_id = e.event_id)
                ORDER BY affinity.save_count DESC, e.start_time, e.event_id
                LIMIT 12
                """, (row, index) -> EventRepository.toSummary(row), userId, EventRepository.PUBLIC_STATUS, userId);
    }

    public List<HeatmapPoint> heatmapForUser(int userId) {
        return jdbc.query("""
                SELECT e.event_id, e.title, e.area, e.latitude, e.longitude, COUNT(*) AS check_in_count
                FROM attendance a JOIN event e ON e.event_id = a.event_id
                WHERE a.user_id = ?
                  AND e.latitude BETWEEN -90 AND 90
                  AND e.longitude BETWEEN -180 AND 180
                GROUP BY e.event_id, e.title, e.area, e.latitude, e.longitude
                ORDER BY e.event_id
                """, (row, index) -> new HeatmapPoint(row.getInt("event_id"), row.getString("title"),
                row.getString("area"), row.getDouble("latitude"), row.getDouble("longitude"),
                row.getLong("check_in_count")), userId);
    }

    public AttendanceAnalytics analyticsForUser(int userId) {
        Long total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM attendance WHERE user_id = ?",
                Long.class, userId);
        long totalAttended = total != null ? total : 0L;

        List<AttendanceAnalytics.NamedCount> topCategories = jdbc.query("""
                SELECT ec.category_name AS name, COUNT(*) AS attend_count
                FROM attendance a
                JOIN event e ON e.event_id = a.event_id
                JOIN event_category ec ON ec.category_id = e.category_id
                WHERE a.user_id = ?
                GROUP BY ec.category_id, ec.category_name
                ORDER BY attend_count DESC, ec.category_name ASC
                LIMIT 5
                """, (row, index) -> new AttendanceAnalytics.NamedCount(
                row.getString("name"), row.getLong("attend_count")), userId);

        List<AttendanceAnalytics.NamedCount> topAreas = jdbc.query("""
                SELECT e.area AS name, COUNT(*) AS attend_count
                FROM attendance a
                JOIN event e ON e.event_id = a.event_id
                WHERE a.user_id = ?
                GROUP BY e.area
                ORDER BY attend_count DESC, e.area ASC
                LIMIT 5
                """, (row, index) -> new AttendanceAnalytics.NamedCount(
                row.getString("name"), row.getLong("attend_count")), userId);

        List<AttendanceAnalytics.MonthlyCount> monthlyTrends = jdbc.query("""
                SELECT TO_CHAR((a.checked_in_at AT TIME ZONE 'UTC') AT TIME ZONE 'Asia/Dhaka', 'YYYY-MM') AS attend_month,
                       COUNT(*) AS attend_count
                FROM attendance a
                WHERE a.user_id = ?
                GROUP BY attend_month
                ORDER BY attend_month ASC
                """, (row, index) -> new AttendanceAnalytics.MonthlyCount(
                row.getString("attend_month"), row.getLong("attend_count")), userId);

        return new AttendanceAnalytics(totalAttended, topCategories, topAreas, monthlyTrends);
    }
}
