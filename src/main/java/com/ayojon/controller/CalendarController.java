package com.ayojon.controller;

import com.ayojon.model.CalendarEvent;
import com.ayojon.model.CalendarExport;
import com.ayojon.model.CalendarRepository;
import com.ayojon.model.CollectionRepository;
import com.ayojon.model.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * F13 (Nora): downloads events as a calendar file (.ics) or a table (.csv).
 *
 * /api/calendar/export?format=ics                    all upcoming events you saved
 * /api/calendar/export?format=ics&collectionId=5     only the events in that collection of yours
 * /api/calendar/export?format=ics&eventId=12         one published event
 *
 * format can be ics or csv.
 */
@RestController
@RequestMapping("/api/calendar")
public class CalendarController {

    private static final MediaType ICS = MediaType.parseMediaType("text/calendar;charset=UTF-8");
    private static final MediaType CSV = MediaType.parseMediaType("text/csv;charset=UTF-8");

    private final CalendarRepository calendar;
    private final CollectionRepository collections;
    private final UserRepository users;

    public CalendarController(CalendarRepository calendar, CollectionRepository collections,
                              UserRepository users) {
        this.calendar = calendar;
        this.collections = collections;
        this.users = users;
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@RequestParam(defaultValue = "ics") String format,
                                         @RequestParam(required = false) Integer eventId,
                                         @RequestParam(required = false) Integer collectionId,
                                         Principal principal) {
        int userId = CurrentUser.findId(principal, users);

        String type = format.trim().toLowerCase(Locale.ROOT);
        if (!type.equals("ics") && !type.equals("csv")) {
            throw badRequest("Format must be ics or csv.");
        }
        if (eventId != null && collectionId != null) {
            throw badRequest("Choose one event or one collection, not both.");
        }

        if (eventId != null) {
            CalendarEvent event = findEvent(eventId);
            return download(List.of(event), event.title(), "ayojon-event-" + eventId, type);
        }

        List<CalendarEvent> events = findSavedEvents(userId, collectionId);
        String fileName = collectionId == null
                ? "ayojon-saved-events"
                : "ayojon-collection-" + collectionId;
        return download(events, "Ayojon saved events", fileName, type);
    }

    private CalendarEvent findEvent(int eventId) {
        if (eventId <= 0) {
            throw badRequest("A positive eventId is required.");
        }
        return calendar.findPublished(eventId)
                .orElseThrow(() -> notFound("This event could not be found."));
    }

    /** All saved events, or only those in one collection. The collection must belong to this user. */
    private List<CalendarEvent> findSavedEvents(int userId, Integer collectionId) {
        if (collectionId != null) {
            if (collectionId <= 0) {
                throw badRequest("A positive collectionId is required.");
            }
            collections.findOwned(userId, collectionId)
                    .orElseThrow(() -> notFound("This collection could not be found."));
        }

        List<CalendarEvent> events = calendar.findUpcomingSaved(userId, collectionId);
        if (events.isEmpty()) {
            throw notFound("You have no upcoming saved events to export. Save an event first.");
        }
        return events;
    }

    /** Builds the answer. "attachment" tells the browser to save the file instead of showing it. */
    private static ResponseEntity<byte[]> download(List<CalendarEvent> events, String calendarName,
                                                   String fileName, String type) {
        boolean isIcs = type.equals("ics");
        String text = isIcs
                ? CalendarExport.toIcs(events, calendarName, Instant.now())
                : CalendarExport.toCsv(events);
        ContentDisposition saveAsFile = ContentDisposition.attachment()
                .filename(fileName + "." + type)
                .build();

        return ResponseEntity.ok()
                .contentType(isIcs ? ICS : CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION, saveAsFile.toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .body(text.getBytes(StandardCharsets.UTF_8));
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }
}
