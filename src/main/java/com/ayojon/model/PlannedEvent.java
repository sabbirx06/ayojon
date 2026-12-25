package com.ayojon.model;

import java.time.LocalDateTime;

/** One event scheduled inside a user's planner. Times are Dhaka local time. */
public record PlannedEvent(
        int eventId,
        String title,
        String category,
        String area,
        String venueName,
        LocalDateTime startTime,
        LocalDateTime endTime,
        String status,
        boolean verified) {}
