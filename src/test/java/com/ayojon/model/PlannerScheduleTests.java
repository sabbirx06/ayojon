package com.ayojon.model;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlannerScheduleTests {

    private PlannedEvent event(int id, String title, LocalDateTime start, LocalDateTime end, String status) {
        return new PlannedEvent(id, title, "Music", "Banani", "Hall", start, end, status, true);
    }

    @Test
    void detectsNoOverlapsForSeparatedOrBackToBackEvents() {
        var morning = event(1, "Morning Talk",
                LocalDateTime.of(2026, 11, 20, 9, 0),
                LocalDateTime.of(2026, 11, 20, 12, 0),
                "PUBLISHED");
        var backToBack = event(2, "Afternoon Workshop",
                LocalDateTime.of(2026, 11, 20, 12, 0),
                LocalDateTime.of(2026, 11, 20, 15, 0),
                "PUBLISHED");
        var evening = event(3, "Evening Concert",
                LocalDateTime.of(2026, 11, 20, 18, 0),
                LocalDateTime.of(2026, 11, 20, 21, 0),
                "PUBLISHED");

        PlannerSummary summary = PlannerSchedule.summarize(List.of(evening, morning, backToBack));
        assertEquals(List.of(1, 2, 3), summary.events().stream().map(PlannedEvent::eventId).toList());
        assertTrue(summary.overlaps().isEmpty());
        assertTrue(summary.conflictingEventIds().isEmpty());
    }

    @Test
    void detectsPartialAndContainedTimestampOverlaps() {
        var festival = event(10, "All-Day Art Fair",
                LocalDateTime.of(2026, 11, 20, 10, 0),
                LocalDateTime.of(2026, 11, 20, 20, 0),
                "PUBLISHED");
        var jazz = event(11, "Jazz Session",
                LocalDateTime.of(2026, 11, 20, 14, 0),
                LocalDateTime.of(2026, 11, 20, 17, 0),
                "PUBLISHED");
        var food = event(12, "Street Food Pop-up",
                LocalDateTime.of(2026, 11, 20, 16, 0),
                LocalDateTime.of(2026, 11, 20, 21, 0),
                "PUBLISHED");

        PlannerSummary summary = PlannerSchedule.summarize(List.of(food, jazz, festival));
        assertEquals(3, summary.overlaps().size());
        assertEquals(Set.of(10, 11, 12), summary.conflictingEventIds());

        PlannerOverlap firstOverlap = summary.overlaps().getFirst();
        assertEquals(10, firstOverlap.firstEventId());
        assertEquals(11, firstOverlap.secondEventId());
        assertEquals(LocalDateTime.of(2026, 11, 20, 14, 0), firstOverlap.overlapStart());
        assertEquals(LocalDateTime.of(2026, 11, 20, 17, 0), firstOverlap.overlapEnd());
    }

    @Test
    void detectsMidnightSpanningOverlapAndIgnoresCancelledEvents() {
        var lateNight = event(20, "Midnight Qawwali",
                LocalDateTime.of(2026, 11, 20, 22, 0),
                LocalDateTime.of(2026, 11, 21, 2, 0),
                "PUBLISHED");
        var afterparty = event(21, "Rooftop Afterparty",
                LocalDateTime.of(2026, 11, 21, 1, 0),
                LocalDateTime.of(2026, 11, 21, 4, 0),
                "PUBLISHED");
        var cancelled = event(22, "Cancelled Meetup",
                LocalDateTime.of(2026, 11, 20, 23, 0),
                LocalDateTime.of(2026, 11, 21, 1, 30),
                "CANCELLED");

        PlannerSummary summary = PlannerSchedule.summarize(List.of(lateNight, afterparty, cancelled));
        assertEquals(3, summary.events().size());
        assertEquals(1, summary.overlaps().size());
        assertEquals(Set.of(20, 21), summary.conflictingEventIds());
        assertEquals(LocalDateTime.of(2026, 11, 21, 1, 0), summary.overlaps().getFirst().overlapStart());
        assertEquals(LocalDateTime.of(2026, 11, 21, 2, 0), summary.overlaps().getFirst().overlapEnd());
    }
}
