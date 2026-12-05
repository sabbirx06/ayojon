package com.ayojon.model;

/** A personal attendance location; checkInCount never includes another user's check-ins. */
public record HeatmapPoint(int eventId, String title, String area, double latitude, double longitude,
                           long checkInCount) {}
