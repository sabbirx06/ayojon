package com.ayojon.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure domain logic for sorting planned events and detecting overlapping timestamps.
 */
public final class PlannerSchedule {
    private static final Comparator<PlannedEvent> CHRONOLOGICAL = Comparator
            .comparing(PlannedEvent::startTime, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(PlannedEvent::endTime, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparingInt(PlannedEvent::eventId);

    private PlannerSchedule() {}

    /** Returns sorted planned events alongside every active overlapping timestamp pair. */
    public static PlannerSummary summarize(List<PlannedEvent> events) {
        if (events == null || events.isEmpty()) {
            return new PlannerSummary(List.of(), List.of(), Set.of());
        }
        List<PlannedEvent> sorted = new ArrayList<>(events);
        sorted.sort(CHRONOLOGICAL);

        List<PlannerOverlap> overlaps = detectOverlaps(sorted);
        Set<Integer> conflictingIds = new LinkedHashSet<>();
        for (PlannerOverlap overlap : overlaps) {
            conflictingIds.add(overlap.firstEventId());
            conflictingIds.add(overlap.secondEventId());
        }
        return new PlannerSummary(
                List.copyOf(sorted),
                List.copyOf(overlaps),
                Collections.unmodifiableSet(conflictingIds));
    }

    /** Detects every pair of non-cancelled events whose [startTime, endTime) intervals overlap. */
    public static List<PlannerOverlap> detectOverlaps(List<PlannedEvent> sortedEvents) {
        if (sortedEvents == null || sortedEvents.size() < 2) {
            return List.of();
        }
        List<PlannerOverlap> overlaps = new ArrayList<>();
        for (int i = 0; i < sortedEvents.size(); i++) {
            PlannedEvent first = sortedEvents.get(i);
            if (!isEligibleForOverlapCheck(first)) {
                continue;
            }
            for (int j = i + 1; j < sortedEvents.size(); j++) {
                PlannedEvent second = sortedEvents.get(j);
                if (!isEligibleForOverlapCheck(second) || first.eventId() == second.eventId()) {
                    continue;
                }
                if (timestampsOverlap(first.startTime(), first.endTime(), second.startTime(), second.endTime())) {
                    LocalDateTime overlapStart = max(first.startTime(), second.startTime());
                    LocalDateTime overlapEnd = min(first.endTime(), second.endTime());
                    overlaps.add(new PlannerOverlap(
                            first.eventId(), first.title(), first.startTime(), first.endTime(),
                            second.eventId(), second.title(), second.startTime(), second.endTime(),
                            overlapStart, overlapEnd));
                }
            }
        }
        return overlaps;
    }

    private static boolean isEligibleForOverlapCheck(PlannedEvent event) {
        return event != null
                && event.startTime() != null
                && event.endTime() != null
                && !"CANCELLED".equalsIgnoreCase(event.status());
    }

    static boolean timestampsOverlap(LocalDateTime startA, LocalDateTime endA,
                                     LocalDateTime startB, LocalDateTime endB) {
        if (startA.isBefore(endB) && endA.isAfter(startB)) {
            return true;
        }
        if (startA.equals(endA) && startB.equals(endB)) {
            return startA.equals(startB);
        }
        if (startA.equals(endA)) {
            return !startA.isBefore(startB) && startA.isBefore(endB);
        }
        if (startB.equals(endB)) {
            return !startB.isBefore(startA) && startB.isBefore(endA);
        }
        return false;
    }

    private static LocalDateTime max(LocalDateTime a, LocalDateTime b) {
        return a.isAfter(b) ? a : b;
    }

    private static LocalDateTime min(LocalDateTime a, LocalDateTime b) {
        return a.isBefore(b) ? a : b;
    }
}
