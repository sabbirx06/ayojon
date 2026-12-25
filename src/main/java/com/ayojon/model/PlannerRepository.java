package com.ayojon.model;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Parameterized SQL for user event planners in {@code itinerary} and {@code itinerary_item}. */
@Repository
public class PlannerRepository {
    private static final int MAX_ITEMS = 100;
    private static final int PLANNER_LOCK = 2;
    private static final String DEFAULT_PLAN_NAME = "My Planner";
    private static final ZoneId DHAKA = ZoneId.of("Asia/Dhaka");

    private final JdbcTemplate jdbc;

    public PlannerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private void lockUser(int userId) {
        jdbc.query("SELECT pg_advisory_xact_lock(?, ?)", row -> null, PLANNER_LOCK, userId);
    }

    public boolean isInPlanner(int userId, int eventId) {
        Boolean exists = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1
                    FROM itinerary i
                    JOIN itinerary_item ii ON ii.itinerary_id = i.itinerary_id
                    WHERE i.user_id = ? AND ii.event_id = ?
                )
                """, Boolean.class, userId, eventId);
        return Boolean.TRUE.equals(exists);
    }

    public List<PlannedEvent> findPlannedEventsByUserId(int userId) {
        return jdbc.query("""
                SELECT e.event_id, e.title, ec.category_name, e.area, e.venue_name,
                       COALESCE(e.start_time, ii.scheduled_start) AS start_time,
                       COALESCE(e.end_time, ii.scheduled_end) AS end_time,
                       e.status, e.is_verified
                FROM itinerary i
                JOIN itinerary_item ii ON ii.itinerary_id = i.itinerary_id
                JOIN event e ON e.event_id = ii.event_id
                JOIN event_category ec ON ec.category_id = e.category_id
                WHERE i.user_id = ?
                ORDER BY COALESCE(e.start_time, ii.scheduled_start) ASC, e.event_id ASC
                LIMIT ?
                """, (row, index) -> new PlannedEvent(
                row.getInt("event_id"),
                row.getString("title"),
                row.getString("category_name"),
                row.getString("area"),
                row.getString("venue_name"),
                row.getObject("start_time", LocalDateTime.class),
                row.getObject("end_time", LocalDateTime.class),
                row.getString("status"),
                row.getBoolean("is_verified")), userId, MAX_ITEMS);
    }

    /**
     * Adds an event to the user's itinerary, creating the itinerary row on first add.
     * Returns {@code true} if newly inserted, {@code false} if already present.
     */
    @Transactional
    public boolean addEvent(int userId, int eventId, LocalDateTime startTime, LocalDateTime endTime) {
        lockUser(userId);
        if (isInPlanner(userId, eventId)) {
            return false;
        }
        int itineraryId = resolveOrCreateItineraryId(userId, startTime);
        try {
            jdbc.update("""
                    INSERT INTO itinerary_item(itinerary_id, event_id, scheduled_start, scheduled_end)
                    VALUES (?, ?, ?, ?)
                    """,
                    itineraryId,
                    eventId,
                    startTime != null ? Timestamp.valueOf(startTime) : null,
                    endTime != null ? Timestamp.valueOf(endTime) : null);
            return true;
        } catch (DuplicateKeyException ignored) {
            return false;
        }
    }

    public boolean removeEvent(int userId, int eventId) {
        int deleted = jdbc.update("""
                DELETE FROM itinerary_item
                WHERE event_id = ?
                  AND itinerary_id IN (SELECT itinerary_id FROM itinerary WHERE user_id = ?)
                """, eventId, userId);
        return deleted > 0;
    }

    private int resolveOrCreateItineraryId(int userId, LocalDateTime startTime) {
        List<Integer> existing = jdbc.query(
                "SELECT itinerary_id FROM itinerary WHERE user_id = ? ORDER BY itinerary_id ASC LIMIT 1",
                (row, index) -> row.getInt("itinerary_id"),
                userId);
        if (!existing.isEmpty()) {
            return existing.getFirst();
        }
        LocalDate planDate = startTime != null ? startTime.toLocalDate() : LocalDate.now(DHAKA);
        Integer created = jdbc.queryForObject("""
                INSERT INTO itinerary(user_id, plan_name, plan_date)
                VALUES (?, ?, ?)
                RETURNING itinerary_id
                """, Integer.class, userId, DEFAULT_PLAN_NAME, Date.valueOf(planDate));
        if (created == null) {
            throw new IllegalStateException("Failed to create planner itinerary.");
        }
        return created;
    }
}
