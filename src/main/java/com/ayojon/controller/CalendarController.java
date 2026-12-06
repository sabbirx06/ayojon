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
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/*
 * F2 calendar export (Nora). Every URL needs a login (see SecurityConfig: anyRequest().authenticated()).
 *
 * GET /api/calendar/export?format=ics|csv                    your saved upcoming events (all collections)
 * GET /api/calendar/export?format=ics|csv&collectionId=5     only that collection (must be yours, else 404)
 * GET /api/calendar/export?format=ics|csv&eventId=12         one published event (the event page's button)
 *
 * The answer is a file download. Errors are JSON like every other controller: { "message": "..." }.
 */
@RestController
@RequestMapping("/api/calendar")
public class CalendarController {
    static final MediaType ICS = MediaType.parseMediaType("text/calendar;charset=UTF-8");
    static final MediaType CSV = MediaType.parseMediaType("text/csv;charset=UTF-8");
    static final String NOTHING_TO_EXPORT = "You have no upcoming saved events to export. Save an event first.";

    private final CalendarRepository calendar;
    private final CollectionRepository collections;
    private final UserRepository users;

    public CalendarController(CalendarRepository calendar, CollectionRepository collections, UserRepository users) {
        this.calendar = calendar;
        this.collections = collections;
        this.users = users;
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@RequestParam(defaultValue = "ics") String format,
                                         @RequestParam(required = false) Integer eventId,
                                         @RequestParam(required = false) Integer collectionId,
                                         Principal principal) {
        int userId = currentUserId(principal);
        String type = format.trim().toLowerCase(Locale.ROOT);
        if (!type.equals("ics") && !type.equals("csv")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Format must be ics or csv.");
        }
        if (eventId != null && collectionId != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose one event or one collection, not both.");
        }

        List<CalendarEvent> events;
        String calendarName;
        String fileName;
        if (eventId != null) {
            if (eventId <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A positive eventId is required.");
            }
            CalendarEvent event = calendar.findPublished(eventId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This event could not be found."));
            events = List.of(event);
            calendarName = event.title();
            fileName = "ayojon-event-" + eventId + "." + type;
        } else {
            if (collectionId != null) {
                if (collectionId <= 0) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A positive collectionId is required.");
                }
                // someone else's collection answers 404, the same as a missing one
                collections.findOwned(userId, collectionId)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This collection could not be found."));
            }
            events = calendar.findUpcomingSaved(userId, collectionId);
            if (events.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, NOTHING_TO_EXPORT);
            }
            calendarName = "Ayojon saved events";
            fileName = collectionId == null ? "ayojon-saved-events." + type : "ayojon-collection-" + collectionId + "." + type;
        }

        String body = type.equals("ics")
                ? CalendarExport.toIcs(events, calendarName, Instant.now())
                : CalendarExport.toCsv(events);
        return ResponseEntity.ok()
                .contentType(type.equals("ics") ? ICS : CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(fileName).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .body(body.getBytes(StandardCharsets.UTF_8));
    }

    private int currentUserId(Principal principal) {
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists."))
                .id();
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> error(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("message", ex.getReason() == null ? "Request could not be completed." : ex.getReason()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> invalidValue(MethodArgumentTypeMismatchException ex) {
        return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("message", "The value for " + ex.getName() + " is not valid."));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> databaseError() {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("message", "The calendar export is unavailable right now. Please try again."));
    }
}
