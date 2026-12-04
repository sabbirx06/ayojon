package com.ayojon.model;

import java.time.LocalDateTime;

/** Summary of an event followed by a user, including its live status. */
public record FollowedEvent(int eventId, String title, String category, String area, String venueName,
                            LocalDateTime startTime, LocalDateTime endTime, String status,
                            boolean verified, LocalDateTime followedAt) {}
