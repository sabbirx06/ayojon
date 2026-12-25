package com.ayojon.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One published event as it is written into a calendar file (F13, Nora). Times are Dhaka local
 * time, exactly as stored. revision counts the event's logged changes, so a calendar app that
 * imports the file again replaces the old copy with the updated schedule instead of adding a duplicate.
 */
public record CalendarEvent(int id, String title, String description, String category,
                            String venueName, String venueAddress,
                            LocalDateTime startTime, LocalDateTime endTime,
                            BigDecimal price, String ticketUrl,
                            Double latitude, Double longitude, int revision) {}
