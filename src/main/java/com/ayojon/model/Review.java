package com.ayojon.model;

import java.time.LocalDateTime;

/** Persisted rating and brief written review for an attended event. */
public record Review(int id, int eventId, int userId, String reviewerName,
                     int rating, String reviewText, LocalDateTime createdAt) {}
