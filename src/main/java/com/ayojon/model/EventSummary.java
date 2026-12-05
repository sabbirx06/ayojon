package com.ayojon.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** One event card in the Discover search results. Times are Dhaka local time. */
public record EventSummary(int id, String title, String category, String area, String venueName,
                           LocalDateTime startTime, LocalDateTime endTime, BigDecimal price,
                           String posterUrl, boolean verified,
                           Double latitude, Double longitude, Double distanceKm) {

    /** Old form without location. Keeps existing code and tests compiling. */
    public EventSummary(int id, String title, String category, String area, String venueName,
                        LocalDateTime startTime, LocalDateTime endTime, BigDecimal price,
                        String posterUrl, boolean verified) {
        this(id, title, category, area, venueName, startTime, endTime, price, posterUrl, verified,
                null, null, null);
    }
}