package com.ayojon.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** F11 (Nawshin): sorts the planned events and finds the ones that overlap. It uses no database. */
public final class PlannerSchedule {

    /** Earliest start first. If two events start together, the one that ends first comes first. */
    private static final Comparator<PlannedEvent> CHRONOLOGICAL = Comparator
            .comparing(PlannedEvent::startTime, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(PlannedEvent::endTime, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparingInt(PlannedEvent::eventId);

    private PlannerSchedule() {}

    /** The sorted events, the overlapping pairs, and the ids of all events in those pairs. */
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

    /** Compares every event with every event after it. Cancelled events are ignored. */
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
                    LocalDateTime overlapStart = later(first.startTime(), second.startTime());
                    LocalDateTime overlapEnd = earlier(first.endTime(), second.endTime());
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

    /**
     * The overlap rule: A starts before B ends, and A ends after B starts.
     * If one event ends exactly when the next one starts, they do not overlap.
     */
    static boolean timestampsOverlap(LocalDateTime startA, LocalDateTime endA,
                                     LocalDateTime startB, LocalDateTime endB) {
        return startA.equals(startB)
                || (startA.isBefore(endB) && endA.isAfter(startB));
    }

    private static LocalDateTime later(LocalDateTime a, LocalDateTime b) {
        return a.isAfter(b) ? a : b;
    }

    private static LocalDateTime earlier(LocalDateTime a, LocalDateTime b) {
        return a.isBefore(b) ? a : b;
    }
}
