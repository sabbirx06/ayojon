package com.ayojon.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Everything the public event detail page shows. Only published events are returned
 * (see EventRepository.PUBLIC_STATUS), so there is no status field. Times are Dhaka local time.
 */
public record EventDetails(int id, String title, String description, String category, String area,
                           String venueName, String venueAddress, LocalDateTime startTime, LocalDateTime endTime,
                           BigDecimal price, String posterUrl, String ticketUrl,
                           boolean verified, String organizerName, boolean cancelled) {

    /** A published (not cancelled) event; keeps existing code and tests compiling. */
    public EventDetails(int id, String title, String description, String category, String area,
                        String venueName, String venueAddress, LocalDateTime startTime, LocalDateTime endTime,
                        BigDecimal price, String posterUrl, String ticketUrl,
                        boolean verified, String organizerName) {
        this(id, title, description, category, area, venueName, venueAddress, startTime, endTime,
                price, posterUrl, ticketUrl, verified, organizerName, false);
    }
}