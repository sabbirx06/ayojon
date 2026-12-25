package com.ayojon.controller;

import com.ayojon.model.Event;
import com.ayojon.model.EventChangeNotifier;
import com.ayojon.model.EventNotEditableException;
import com.ayojon.model.EventRepository;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * F17 (Nora): changes the time, venue or status of an event that is already public.
 * Organizers (EventController) and admins (AdminController) both use this code.
 */
final class EventUpdateSupport {

    private static final List<String> LIVE_STATUSES = List.of("PUBLISHED", "CANCELLED", "COMPLETED");

    /** The fields of the update form. */
    record LiveEventUpdate(
            String startTime,
            String endTime,
            String venueName,
            String venueAddress,
            String areaName,
            Double latitude,
            Double longitude,
            String status) {
    }

    private EventUpdateSupport() {
    }

    /**
     * Three steps: check the form, save the change with a line in the change log, tell the followers.
     * Returns the event's new status.
     */
    static String applyPublishedUpdate(Event event, int changedBy, LiveEventUpdate update,
                                       EventRepository events, EventChangeNotifier notifier) {
        // Step 1: check the form
        checkForm(update);
        Timestamp start = parseTime(update.startTime());
        Timestamp end = parseTime(update.endTime());
        checkTimeOrder(start, end);
        String status = chooseStatus(event, update);

        String venueName = update.venueName().trim();
        String venueAddress = update.venueAddress().trim();
        String areaName = update.areaName().trim();

        // Step 2: save it, with a line for the public change log
        String summary = notifier.describeChanges(event, start.toLocalDateTime(), end.toLocalDateTime(),
                venueName, venueAddress, areaName, status);
        if (summary == null || summary.isEmpty()) {
            summary = "Updated live event details";
        }
        try {
            events.updatePublishedDetails(event.eventId(), changedBy, venueName, venueAddress, areaName,
                    update.latitude(), update.longitude(), start, end, status, summary);
        } catch (EventNotEditableException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This event cannot be updated in its current state.");
        }

        // Step 3: tell the followers
        notifier.notifyIfChanged(event, start.toLocalDateTime(), end.toLocalDateTime(),
                venueName, venueAddress, areaName, status);
        return status;
    }

    private static void checkForm(LiveEventUpdate update) {
        if (update.startTime() == null || update.endTime() == null) {
            throw badRequest("Start and end times are required.");
        }
        if (isBlank(update.venueName())) {
            throw badRequest("Venue name is required.");
        }
        if (isBlank(update.venueAddress())) {
            throw badRequest("Venue address is required.");
        }
        if (isBlank(update.areaName())) {
            throw badRequest("Area is required.");
        }
        if (update.latitude() == null || update.longitude() == null) {
            throw badRequest("Coordinates are required.");
        }
    }

    /** Keeps the old status if the form did not send one. */
    private static String chooseStatus(Event event, LiveEventUpdate update) {
        String status = isBlank(update.status()) ? event.status() : update.status().trim();
        if (!LIVE_STATUSES.contains(status)) {
            throw badRequest("Status must be PUBLISHED, CANCELLED, or COMPLETED.");
        }
        return status;
    }

    // ==================== Also used by EventController ====================

    /** Reads a time like "2026-11-20T18:00". */
    static Timestamp parseTime(String text) {
        try {
            return Timestamp.valueOf(LocalDateTime.parse(text));
        } catch (DateTimeParseException error) {
            throw badRequest("Invalid date/time format.");
        }
    }

    static void checkTimeOrder(Timestamp start, Timestamp end) {
        if (!end.after(start)) {
            throw badRequest("End time must be after start time.");
        }
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
