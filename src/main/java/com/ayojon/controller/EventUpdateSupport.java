package com.ayojon.controller;

import com.ayojon.model.Event;
import com.ayojon.model.EventChangeNotifier;
import com.ayojon.model.EventNotEditableException;
import com.ayojon.model.EventRepository;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Shared validation and notification flow when updating a live event's time, venue, or status. */
final class EventUpdateSupport {
    static final List<String> LIVE_STATUSES = List.of("PUBLISHED", "CANCELLED", "COMPLETED");

    record LiveEventUpdate(String startTime, String endTime, String venueName, String venueAddress,
                           String areaName, Double latitude, Double longitude, String status) {}

    private EventUpdateSupport() {}

    static Timestamp parseTime(String value) {
        try {
            return Timestamp.valueOf(LocalDateTime.parse(value));
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid date/time format.");
        }
    }

    static String applyPublishedUpdate(Event existing, int actorUserId, LiveEventUpdate update,
                                       EventRepository events, EventChangeNotifier notifier) {
        if (update.startTime() == null || update.endTime() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Start and end times are required.");
        }
        if (update.venueName() == null || update.venueName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Venue name is required.");
        }
        if (update.venueAddress() == null || update.venueAddress().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Venue address is required.");
        }
        if (update.areaName() == null || update.areaName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Area is required.");
        }
        if (update.latitude() == null || update.longitude() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Coordinates are required.");
        }

        Timestamp start = parseTime(update.startTime());
        Timestamp end = parseTime(update.endTime());
        if (!end.after(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "End time must be after start time.");
        }

        String targetStatus = (update.status() == null || update.status().isBlank())
                ? existing.status()
                : update.status().trim();
        if (!LIVE_STATUSES.contains(targetStatus)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Status must be PUBLISHED, CANCELLED, or COMPLETED.");
        }

        String venueName = update.venueName().trim();
        String venueAddress = update.venueAddress().trim();
        String areaName = update.areaName().trim();
        LocalDateTime startLocal = start.toLocalDateTime();
        LocalDateTime endLocal = end.toLocalDateTime();

        String changeSummary = notifier != null
                ? notifier.describeChanges(existing, startLocal, endLocal, venueName, venueAddress, areaName, targetStatus)
                : null;
        String logDescription = (changeSummary == null || changeSummary.isEmpty())
                ? "Updated live event details"
                : changeSummary;

        try {
            events.updatePublishedDetails(existing.eventId(), actorUserId, venueName, venueAddress,
                    areaName, update.latitude(), update.longitude(), start, end, targetStatus, logDescription);
        } catch (EventNotEditableException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This event cannot be updated in its current state.");
        }

        if (notifier != null) {
            notifier.notifyIfChanged(existing, startLocal, endLocal, venueName, venueAddress, areaName, targetStatus);
        }
        return targetStatus;
    }
}
