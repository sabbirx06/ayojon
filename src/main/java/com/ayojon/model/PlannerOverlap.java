package com.ayojon.model;

import java.time.LocalDateTime;

/** One detected timestamp collision between two events in a user's planner. */
public record PlannerOverlap(
        int firstEventId,
        String firstEventTitle,
        LocalDateTime firstStartTime,
        LocalDateTime firstEndTime,
        int secondEventId,
        String secondEventTitle,
        LocalDateTime secondStartTime,
        LocalDateTime secondEndTime,
        LocalDateTime overlapStart,
        LocalDateTime overlapEnd) {}
