package com.ayojon.model;

import java.util.List;
import java.util.Set;

/** Full planner snapshot including scheduled events and any detected timestamp overlaps. */
public record PlannerSummary(
        List<PlannedEvent> events,
        List<PlannerOverlap> overlaps,
        Set<Integer> conflictingEventIds) {}
