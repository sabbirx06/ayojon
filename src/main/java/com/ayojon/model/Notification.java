package com.ayojon.model;

import java.time.LocalDateTime;

/** Persisted user notification for a followed event change. */
public record Notification(int id, int userId, Integer eventId, String eventTitle,
                           String message, boolean read, LocalDateTime createdAt) {}
