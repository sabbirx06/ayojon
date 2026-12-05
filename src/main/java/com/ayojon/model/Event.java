package com.ayojon.model;

public record Event(int eventId, int organizerId, String organizerName,
                    String categoryName, String venueName, String areaName,
                    String title, String description,
                    String startTime, String endTime,
                    String ticketUrl, String status, String createdAt,
                    String latestDecision, String latestNote,
                    String posterUrl, String venueAddress,
                    Double latitude, Double longitude, boolean verified) {

    /** Older form without address, coordinates and verified flag; keeps existing code and tests compiling. */
    public Event(int eventId, int organizerId, String organizerName,
                 String categoryName, String venueName, String areaName,
                 String title, String description,
                 String startTime, String endTime,
                 String ticketUrl, String status, String createdAt,
                 String latestDecision, String latestNote,
                 String posterUrl) {
        this(eventId, organizerId, organizerName, categoryName, venueName, areaName,
                title, description, startTime, endTime, ticketUrl, status, createdAt,
                latestDecision, latestNote, posterUrl, null, null, null, false);
    }
}