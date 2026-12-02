package com.ayojon.model;

import java.time.LocalDate;

/**
 * Discover filters. A null value means "not filtered".
 * price is "free" or "paid"; from and until are calendar days, both inclusive.
 */
public record EventFilter(String query, Integer categoryId, String city,
                          LocalDate from, LocalDate until, String price,
                          Double lat, Double lng, Integer radiusKm) {

    /** No location filter. Keeps older 6-argument calls working. */
    public EventFilter(String query, Integer categoryId, String city,
                       LocalDate from, LocalDate until, String price) {
        this(query, categoryId, city, from, until, price, null, null, null);
    }
}