package com.ayojon.controller;

import com.ayojon.model.EventChange;
import com.ayojon.model.Event;
import com.ayojon.model.EventCategory;
import com.ayojon.model.EventDetails;
import com.ayojon.model.EventFilter;
import com.ayojon.model.EventNotEditableException;
import com.ayojon.model.EventRepository;
import com.ayojon.model.EventSummary;
import com.ayojon.model.UserRepository;
import java.security.Principal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/*
 * /api/events. Every URL needs a login (see SecurityConfig).
 * - Discovery (F5, F6), any logged-in user: search, categories, public event details.
 *   Only published events are visible here.
 * - Organizer: submit, list own submissions (any status), edit own drafts.
 * Admins review events through AdminController (/api/admin/events/...).
 */
@RestController
@RequestMapping("/api/events")
public class EventController {
    private final EventRepository events;
    private final UserRepository users;

    public EventController(EventRepository events, UserRepository users) {
        this.events = events;
        this.users = users;
    }

    // ---------------------------------------------------------------- discovery (F5, F6)

    @GetMapping
    public List<EventSummary> search(@RequestParam(required = false) String q,
                                     @RequestParam(required = false) Integer categoryId,
                                     @RequestParam(required = false) String city,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate until,
                                     @RequestParam(required = false) String price,
                                     @RequestParam(required = false) Double lat,
                                     @RequestParam(required = false) Double lng,
                                     @RequestParam(required = false) Integer radiusKm)  {
        String query = blankToNull(q);
        String priceFilter = blankToNull(price);
        if (query != null && query.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Search text can be at most 100 characters.");
        }
        if (priceFilter != null && !List.of("free", "paid").contains(priceFilter)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Price must be free or paid.");
        }
        if (from != null && until != null && from.isAfter(until)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The From date must be on or before the Until date.");
        }
        if ((lat == null) != (lng == null)) {
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Latitude and longitude must be given together.");
        }
        if (lat != null) {
            if (!Double.isFinite(lat) || lat < -90 || lat > 90 || !Double.isFinite(lng) || lng < -180 || lng > 180) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The location is not valid.");
            }
            if (radiusKm == null) radiusKm = 10;
            if (radiusKm < 1 || radiusKm > 100) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Radius must be between 1 and 100 km.");
            }
        } else {
            radiusKm = null;
        }
        return events.search(new EventFilter(query, categoryId, blankToNull(city), from, until, priceFilter,
            lat, lng, radiusKm));
            
    }

    @GetMapping("/categories")
    public List<EventCategory> categories() {
        return events.categories();
    }

    /** Public event details. Drafts and rejected submissions answer 404, the same as a missing event. */
    @GetMapping("/{id:\\d+}")
    public EventDetails details(@PathVariable int id) {
            return events.findPublicById(id)
                .or(() -> events.findCancelledById(id))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This event could not be found."));    
    }

    /** Public audit trail. Drafts and rejected events answer 404, the same as a missing event. */
    @GetMapping("/{id:\\d+}/changes")
    public List<EventChange> changes(@PathVariable int id) {
        if (events.findPublicById(id).isEmpty() && events.findCancelledById(id).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "This event could not be found.");
        }
        return events.findChanges(id);
    }

    // ---------------------------------------------------------------- organizer

    public record EventSubmission(String title, String description, String startTime, String endTime,
                                  String venueName, String venueAddress, String areaName,
                                  String categoryName, String ticketUrl,
                                  Double latitude, Double longitude,
                                  String posterUrl) {}   // ADDED (poster)

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> create(@RequestBody EventSubmission s, Principal principal) {
        var organizer = users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        validate(s);
        Timestamp start = parseTime(s.startTime());
        Timestamp end = parseTime(s.endTime());
        if (!end.after(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "End time must be after start time.");
        }
        events.create(organizer.id(), s.categoryName().trim(), s.venueName().trim(),
                s.venueAddress().trim(), s.areaName().trim(),
                s.latitude(), s.longitude(),
                s.title().trim(), s.description() == null ? "" : s.description().trim(),
                start, end, s.ticketUrl() == null || s.ticketUrl().isBlank() ? null : s.ticketUrl().trim(),
                posterOrNull(s.posterUrl()));   // ADDED (poster)
        return Map.of("message", "Event submitted for review.");
    }

    /** The organizer's own submissions in every status, including drafts and rejected ones. */
    @GetMapping("/mine")
    public List<Event> mine(Principal principal) {
        var organizer = users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        return events.findByOrganizerId(organizer.id());
    }

    @PutMapping("/{id}")
    public Map<String, String> update(@PathVariable int id, @RequestBody EventSubmission s, Principal principal) {
        var organizer = users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        var existing = events.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));
        if (existing.organizerId() != organizer.id()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only edit your own events.");
        }
        if (!"DRAFT".equals(existing.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only draft events can be edited.");
        }
        validate(s);
        Timestamp start = parseTime(s.startTime());
        Timestamp end = parseTime(s.endTime());
        if (!end.after(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "End time must be after start time.");
        }
        try {
            events.update(id, organizer.id(), s.categoryName().trim(), s.venueName().trim(),
                    s.venueAddress().trim(), s.areaName().trim(),
                    s.latitude(), s.longitude(),
                    s.title().trim(), s.description() == null ? "" : s.description().trim(),
                    start, end, s.ticketUrl() == null || s.ticketUrl().isBlank() ? null : s.ticketUrl().trim(),
                    posterOrNull(s.posterUrl()));
        } catch (EventNotEditableException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This event was already reviewed and can no longer be edited.");
        }
        return Map.of("message", "Event updated and resubmitted for review.");
    }

    public record ScheduleUpdate(String startTime, String endTime, String venueName, String venueAddress,
                                 String areaName, Double latitude, Double longitude) {}

    public record CancelRequest(String reason) {}

    /** Organizer changes the schedule or venue of a published event. No re-review; every change is logged. */
    @PutMapping("/{id}/schedule")
    public Map<String, String> updateSchedule(@PathVariable int id, @RequestBody ScheduleUpdate s, Principal principal) {
        var organizer = users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        var existing = ownEvent(id, organizer.id());
        require("PUBLISHED".equals(existing.status()),
                "Only published events can have their schedule changed. Drafts are changed with Edit & Resubmit.");
        require(s.startTime() != null && s.endTime() != null, "Start and end times are required.");
        require(s.venueName() != null && !s.venueName().isBlank(), "Venue name is required.");
        require(s.venueAddress() != null && !s.venueAddress().isBlank(), "Venue address is required.");
        require(s.areaName() != null && !s.areaName().isBlank(), "Area is required.");
        require(s.latitude() != null && s.longitude() != null, "Coordinates are required.");
        require(s.latitude() >= -90 && s.latitude() <= 90 && s.longitude() >= -180 && s.longitude() <= 180,
                "Coordinates are not valid (latitude -90 to 90, longitude -180 to 180).");
        Timestamp start = parseTime(s.startTime());
        Timestamp end = parseTime(s.endTime());
        require(end.after(start), "End time must be after start time.");

        List<String> changes;
        try {
            changes = events.updateSchedule(id, organizer.id(), start, end, s.venueName().trim(),
                    s.venueAddress().trim(), s.areaName().trim(), s.latitude(), s.longitude());
        } catch (EventNotEditableException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This event can no longer be edited.");
        }
        require(!changes.isEmpty(), "Nothing was changed.");
        return Map.of("message", "Event updated. " + changes.size()
                + (changes.size() == 1 ? " change was" : " changes were") + " added to the public history.");
    }

    /** Organizer cancels their own event. A reason is required and becomes part of the public history. */
    @PostMapping("/{id}/cancel")
    public Map<String, String> cancel(@PathVariable int id, @RequestBody CancelRequest request, Principal principal) {
        var organizer = users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        var existing = ownEvent(id, organizer.id());
        String reason = request.reason() == null ? "" : request.reason().trim();
        require(!reason.isEmpty(), "Please give a reason for cancelling.");
        require(reason.length() <= 500, "The reason can be at most 500 characters.");
        require("PUBLISHED".equals(existing.status()) || "DRAFT".equals(existing.status()),
                "This event can no longer be cancelled.");
        try {
            events.cancel(id, organizer.id(), reason);
        } catch (EventNotEditableException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This event can no longer be cancelled.");
        }
        return Map.of("message", "Event cancelled.");
    }

    /** The organizer's own event in any status, or 404 / 403. */
    private Event ownEvent(int id, int organizerId) {
        var existing = events.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));
        if (existing.organizerId() != organizerId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only change your own events.");
        }
        return existing;
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private void validate(EventSubmission s) {
        if (s.title() == null || s.title().isBlank() || s.title().length() > 255) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Event title is required (max 255 characters).");
        }
        if (s.startTime() == null || s.endTime() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Start and end times are required.");
        }
        if (s.venueName() == null || s.venueName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Venue name is required.");
        }
        if (s.venueAddress() == null || s.venueAddress().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Venue address is required.");
        }
        if (s.areaName() == null || s.areaName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Area is required.");
        }
        if (s.categoryName() == null || s.categoryName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Category is required.");
        }
        if (s.latitude() == null || s.longitude() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Coordinates are required.");
        }
        if (s.latitude() < -90 || s.latitude() > 90 || s.longitude() < -180 || s.longitude() > 180) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Coordinates are not valid (latitude -90 to 90, longitude -180 to 180).");
        }
        // ADDED (poster): the poster link is optional, but if present it must be an http(s) URL
        if (s.posterUrl() != null && !s.posterUrl().isBlank()
                && (!s.posterUrl().trim().matches("^https?://\\S+$") || s.posterUrl().length() > 2000)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The poster link must be a valid http(s) URL.");
        }
    }

    // ADDED (poster)
    private String posterOrNull(String url) {
        return url == null || url.isBlank() ? null : url.trim();
    }

    private Timestamp parseTime(String value) {
        try {
            return Timestamp.valueOf(LocalDateTime.parse(value));
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid date/time format.");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    // ---------------------------------------------------------------- errors

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> error(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode())
                .body(Map.of("message", ex.getReason() == null ? "Request could not be completed." : ex.getReason()));
    }

    /** e.g. from=tomorrow or categoryId=music */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> invalidValue(MethodArgumentTypeMismatchException exception) {
        return ResponseEntity.badRequest().body(Map.of("message", "The value for " + exception.getName() + " is not valid."));
    }
}
