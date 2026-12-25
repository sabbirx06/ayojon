package com.ayojon.model;

import com.ayojon.model.AttendanceAnalytics.MonthlyCount;
import com.ayojon.model.AttendanceAnalytics.NamedCount;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** F2, F19 and F20 (Sabbir): SQL for the heat map, recommendations and attendance dashboard. */
@Repository
public class InsightsRepository {

    private final JdbcTemplate jdbc;

    public InsightsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ==================== F19: recommendations ====================

    /**
     * Suggests up to 12 upcoming events from the categories this user saves the most.
     *
     * saved_events:      every event the user saved (DISTINCT, so two collections count once)
     * category_affinity: how many of those events are in each category
     */
    public List<EventSummary> recommendationsForUser(int userId) {
        String sql = """
                WITH saved_events AS (
                    SELECT DISTINCT ce.event_id
                    FROM collection_event ce
                    JOIN collection c ON c.collection_id = ce.collection_id
                    WHERE c.user_id = ?
                ),
                category_affinity AS (
                    SELECT saved.category_id, COUNT(*) AS save_count
                    FROM saved_events s
                    JOIN event saved ON saved.event_id = s.event_id
                    GROUP BY saved.category_id
                )
                SELECT e.event_id, e.title, ec.category_name, e.area, e.venue_name,
                       e.start_time, e.end_time, e.base_price, e.poster_url, e.is_verified,
                       e.latitude, e.longitude
                FROM event e
                JOIN event_category ec ON ec.category_id = e.category_id
                JOIN category_affinity affinity ON affinity.category_id = e.category_id
                WHERE e.status = ?
                  AND e.end_time >= (now() AT TIME ZONE 'Asia/Dhaka')
                  AND NOT EXISTS (SELECT 1 FROM saved_events s WHERE s.event_id = e.event_id)
                  AND NOT EXISTS (SELECT 1 FROM attendance a WHERE a.user_id = ? AND a.event_id = e.event_id)
                ORDER BY affinity.save_count DESC, e.start_time, e.event_id
                LIMIT 12
                """;
        return jdbc.query(sql, (row, rowNumber) -> EventRepository.toSummary(row),
                userId, EventRepository.PUBLIC_STATUS, userId);
    }

    // ==================== F2: heat map ====================

    /** Every event this user checked in to that has a valid position on the map. */
    public List<HeatmapPoint> heatmapForUser(int userId) {
        String sql = """
                SELECT e.event_id, e.title, e.area, e.latitude, e.longitude,
                       COUNT(*) AS check_in_count
                FROM attendance a
                JOIN event e ON e.event_id = a.event_id
                WHERE a.user_id = ?
                  AND e.latitude BETWEEN -90 AND 90
                  AND e.longitude BETWEEN -180 AND 180
                GROUP BY e.event_id, e.title, e.area, e.latitude, e.longitude
                ORDER BY e.event_id
                """;
        return jdbc.query(sql, this::toHeatmapPoint, userId);
    }

    // ==================== F20: attendance dashboard ====================

    /** Collects the four parts of the dashboard. Each part is one small query below. */
    public AttendanceAnalytics analyticsForUser(int userId) {
        return new AttendanceAnalytics(
                countAttended(userId),
                findTopCategories(userId),
                findTopAreas(userId),
                countByMonth(userId));
    }

    private long countAttended(int userId) {
        String sql = "SELECT COUNT(*) FROM attendance WHERE user_id = ?";
        Long total = jdbc.queryForObject(sql, Long.class, userId);
        return total == null ? 0 : total;
    }

    private List<NamedCount> findTopCategories(int userId) {
        String sql = """
                SELECT ec.category_name AS name, COUNT(*) AS attend_count
                FROM attendance a
                JOIN event e ON e.event_id = a.event_id
                JOIN event_category ec ON ec.category_id = e.category_id
                WHERE a.user_id = ?
                GROUP BY ec.category_id, ec.category_name
                ORDER BY attend_count DESC, ec.category_name ASC
                LIMIT 5
                """;
        return jdbc.query(sql, this::toNamedCount, userId);
    }

    private List<NamedCount> findTopAreas(int userId) {
        String sql = """
                SELECT e.area AS name, COUNT(*) AS attend_count
                FROM attendance a
                JOIN event e ON e.event_id = a.event_id
                WHERE a.user_id = ?
                GROUP BY e.area
                ORDER BY attend_count DESC, e.area ASC
                LIMIT 5
                """;
        return jdbc.query(sql, this::toNamedCount, userId);
    }

    /** Check-in times are saved in UTC, so they are changed to Dhaka time before taking the month. */
    private List<MonthlyCount> countByMonth(int userId) {
        String sql = """
                SELECT TO_CHAR((a.checked_in_at AT TIME ZONE 'UTC') AT TIME ZONE 'Asia/Dhaka', 'YYYY-MM') AS attend_month,
                       COUNT(*) AS attend_count
                FROM attendance a
                WHERE a.user_id = ?
                GROUP BY attend_month
                ORDER BY attend_month ASC
                """;
        return jdbc.query(sql, this::toMonthlyCount, userId);
    }

    // ==================== Turning one database row into one Java object ====================

    private HeatmapPoint toHeatmapPoint(ResultSet row, int rowNumber) throws SQLException {
        return new HeatmapPoint(
                row.getInt("event_id"),
                row.getString("title"),
                row.getString("area"),
                row.getDouble("latitude"),
                row.getDouble("longitude"),
                row.getLong("check_in_count"));
    }

    private NamedCount toNamedCount(ResultSet row, int rowNumber) throws SQLException {
        return new NamedCount(row.getString("name"), row.getLong("attend_count"));
    }

    private MonthlyCount toMonthlyCount(ResultSet row, int rowNumber) throws SQLException {
        return new MonthlyCount(row.getString("attend_month"), row.getLong("attend_count"));
    }
}
