package com.ayojon.model;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** F3 (Sabbir): all SQL for points, badges and the leaderboard. */
@Repository
public class BadgeRepository {

    /** Change this number to give more or fewer points for each check-in. */
    private static final int POINTS_PER_CHECK_IN = 50;

    private final JdbcTemplate jdbc;

    public BadgeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Runs after every new check-in: first add the points, then give every badge they unlock. */
    public void awardAttendancePointsAndBadges(int userId, int attendanceId) {
        String addPoints = """
                UPDATE users
                SET points = COALESCE(points, 0) + ?
                WHERE user_id = ?
                """;
        jdbc.update(addPoints, POINTS_PER_CHECK_IN, userId);

        // ON CONFLICT DO NOTHING: skip the badges this user already has.
        String giveBadges = """
                INSERT INTO user_badge (user_id, badge_id, attendance_id)
                SELECT ?, b.badge_id, ?
                FROM badge b
                JOIN users u ON u.user_id = ?
                WHERE u.points >= b.milestone_points
                ON CONFLICT (user_id, badge_id) DO NOTHING
                """;
        jdbc.update(giveBadges, userId, attendanceId, userId);
    }

    /** Users with the most points first. If points are equal, more check-ins wins. */
    public List<LeaderboardEntry> getLeaderboard(int limit) {
        String sql = """
                SELECT u.user_id,
                       u.name,
                       COALESCE(u.points, 0) AS points,
                       COUNT(a.attendance_id) AS check_in_count
                FROM users u
                LEFT JOIN attendance a ON a.user_id = u.user_id
                WHERE u.role = 'USER'
                GROUP BY u.user_id, u.name, u.points
                ORDER BY points DESC, check_in_count DESC, u.user_id ASC
                LIMIT ?
                """;
        return jdbc.query(sql, this::toLeaderboardEntry, limit);
    }

    public List<Badge> findAllBadges() {
        String sql = """
                SELECT badge_id, badge_name, milestone_points, description
                FROM badge
                ORDER BY milestone_points ASC
                """;
        return jdbc.query(sql, this::toBadge);
    }

    /** The badges one user has earned, newest first. */
    public List<Badge> findBadgesByUserId(int userId) {
        String sql = """
                SELECT b.badge_id, b.badge_name, b.milestone_points, b.description
                FROM badge b
                JOIN user_badge ub ON ub.badge_id = b.badge_id
                WHERE ub.user_id = ?
                ORDER BY ub.earned_at DESC
                """;
        return jdbc.query(sql, this::toBadge, userId);
    }

    // ==================== Turning one database row into one Java object ====================

    private Badge toBadge(ResultSet row, int rowNumber) throws SQLException {
        return new Badge(
                row.getInt("badge_id"),
                row.getString("badge_name"),
                row.getInt("milestone_points"),
                row.getString("description"));
    }

    private LeaderboardEntry toLeaderboardEntry(ResultSet row, int rowNumber) throws SQLException {
        return new LeaderboardEntry(
                row.getInt("user_id"),
                row.getString("name"),
                row.getInt("points"),
                row.getInt("check_in_count"));
    }
}
