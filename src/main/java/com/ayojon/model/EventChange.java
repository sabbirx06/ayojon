package com.ayojon.model;

import java.time.LocalDateTime;

/** One line of an event's public audit trail. */
public record EventChange(int id, String description, LocalDateTime changedAt) {}
