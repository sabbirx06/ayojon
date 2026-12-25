package com.ayojon.controller;

import com.ayojon.model.Event;
import com.ayojon.model.EventCategory;
import com.ayojon.model.EventChange;
import com.ayojon.model.EventChangeNotifier;
import com.ayojon.model.EventDetails;
import com.ayojon.model.EventFilter;
import com.ayojon.model.EventNotEditableException;
import com.ayojon.model.EventRepository;
import com.ayojon.model.EventSummary;
import com.ayojon.model.UserRepository;
import java.security.Principal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Everything under /api/events.
 *
 * F1 (Nora): events near me. F5 (Tasnia): search and filters. F6 (Tasnia): the event page.
 * F16 (Nora): submit an event. F17 (Nora): change or cancel an event, and its change log.
 *
 * All of it needs a login. Submitting and changing also need the ORGANIZER role (see SecurityConfig).
 */
@RestController
@RequestMapping("/api/events")
public class EventController {

    private static final int MAX_SEARCH_LENGTH = 100;
    private static final int DEFAULT_RADIUS_KM = 10;
    private static final int MAX_RADIUS_KM = 100;

    private final EventRepository events;
    private final UserRepository users;
    private final EventChangeNotifier notifier;

    public EventController(EventRepository events, UserRepository users, EventChangeNotifier notifier) {
        this.events = events;
        this.users = users;
        this.notifier = notifier;
    }

    // ==================== F5 search and F1 nearby ====================

    /** Every filter is optional. Example: /api/events?q=music&city=Dhaka&price=free */
    @GetMapping
    public List<EventSummary> search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer categoryId,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate until,
            @RequestParam(required = false) String price,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(required = false) Integer radiusKm) {

        String searchText = blankToNull(q);
        String priceFilter = blankToNull(price);

        if (searchText != null && searchText.length() > MAX_SEARCH_LENGTH) {
            throw badRequest("Search text can be at most 100 characters.");
        }
        if (priceFilter != null && !priceFilter.equals("free") && !priceFilter.equals("paid")) {
            throw badRequest("Price must be free or paid.");
        }
        if (from != null && until != null && from.isAfter(until)) {
            throw badRequest("The From date must be on or before the Until date.");
        }

        Integer radius = checkLocation(lat, lng, radiusKm);

        return events.search(new EventFilter(
                searchText, categoryId, blankToNull(city), from, until, priceFilter, lat, lng, radius));
    }

    /** F1: checks the user's position. Returns the radius to use, or null if no position was sent. */
    private static Integer checkLocation(Double lat, Double lng, Integer radiusKm) {
        if (lat == null && lng == null) {
            return null;
        }
        if (lat == null || lng == null) {
            throw badRequest("Latitude and longitude must be given together.");
        }
        if (!isValidPosition(lat, lng)) {
            throw badRequest("The location is not valid.");
        }

        int radius = radiusKm == null ? DEFAULT_RADIUS_KM : radiusKm;
        if (radius < 1 || radius > MAX_RADIUS_KM) {
            throw badRequest("Radius must be between 1 and 100 km.");
        }
        return radius;
    }

    @GetMapping("/categories")
    public List<EventCategory> categories() {
        return events.categories();
    }

    // ==================== F6 event page ====================

    /** Drafts and rejected events answer "not found", the same as an event that does not exist. */
    @GetMapping("/{id:\\d+}")
    public EventDetails details(@PathVariable int id) {
        return events.findPublicById(id)
                .or(() -> events.findCancelledById(id))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "This event could not be found."));
    }

    // ==================== F17 change log ====================

    @GetMapping("/{id:\\d+}/changes")
    public List<EventChange> changes(@PathVariable int id) {
        details(id); // answers "not found" if this event is not public
        return events.findChanges(id);
    }

    // ==================== F16 submit an event ====================

    /** The fields of the event form. */
    public record EventSubmission(
            String title,
            String description,
            String startTime,
            String endTime,
            String venueName,
            String venueAddress,
            String areaName,
            String categoryName,
            String ticketUrl,
            Double latitude,
            Double longitude,
            String posterUrl) {
    }

    /** A new event is saved as a DRAFT. It becomes public after an admin approves it. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> create(@RequestBody EventSubmission form, Principal principal) {
        int organizerId = CurrentUser.findId(principal, users);
        checkForm(form);
        Timestamp start = EventUpdateSupport.parseTime(form.startTime());
        Timestamp end = EventUpdateSupport.parseTime(form.endTime());
        EventUpdateSupport.checkTimeOrder(start, end);

        events.create(
                organizerId,
                form.categoryName().trim(),
                form.venueName().trim(),
                form.venueAddress().trim(),
                form.areaName().trim(),
                form.latitude(),
                form.longitude(),
                form.title().trim(),
                descriptionOf(form),
                start,
                end,
                blankToNull(form.ticketUrl()),
                blankToNull(form.posterUrl()));
        return Map.of("message", "Event submitted for review.");
    }

    /** The organizer's own events in every status, including drafts and rejected ones. */
    @GetMapping("/mine")
    public List<Event> mine(Principal principal) {
        return events.findByOrganizerId(CurrentUser.findId(principal, users));
    }

    /** Edits a draft and sends it to the admins again. */
    @PutMapping("/{id}")
    public Map<String, String> update(@PathVariable int id, @RequestBody EventSubmission form,
                                      Principal principal) {
        int organizerId = CurrentUser.findId(principal, users);
        Event event = findOwnEvent(id, organizerId);
        if (!event.status().equals("DRAFT")) {
            throw badRequest("Only draft events can be edited.");
        }

        checkForm(form);
        Timestamp start = EventUpdateSupport.parseTime(form.startTime());
        Timestamp end = EventUpdateSupport.parseTime(form.endTime());
        EventUpdateSupport.checkTimeOrder(start, end);

        try {
            events.update(
                    id,
                    organizerId,
                    form.categoryName().trim(),
                    form.venueName().trim(),
                    form.venueAddress().trim(),
                    form.areaName().trim(),
                    form.latitude(),
                    form.longitude(),
                    form.title().trim(),
                    descriptionOf(form),
                    start,
                    end,
                    blankToNull(form.ticketUrl()),
                    blankToNull(form.posterUrl()));
        } catch (EventNotEditableException error) {
            // An admin reviewed the event while the organizer was still editing it.
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This event was already reviewed and can no longer be edited.");
        }
        return Map.of("message", "Event updated and resubmitted for review.");
    }

    /** Deletes an event that is not approved yet. A published event can only be cancelled (F17). */
    @DeleteMapping("/{id:\\d+}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable int id, Principal principal) {
        findOwnEvent(id, CurrentUser.findId(principal, users));
        if (!events.deleteDraft(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This event was already reviewed and can no longer be deleted.");
        }
    }

    // ==================== F17 change or cancel a published event ====================

    @PutMapping("/{id}/details")
    public Map<String, String> updatePublishedDetails(
            @PathVariable int id,
            @RequestBody EventUpdateSupport.LiveEventUpdate update,
            Principal principal) {
        int organizerId = CurrentUser.findId(principal, users);
        Event event = findOwnEvent(id, organizerId);
        if (event.status().equals("DRAFT") || event.status().equals("CANCELLED")) {
            throw badRequest("Only published events can update live schedule, venue, or status.");
        }

        String status = EventUpdateSupport.applyPublishedUpdate(
                event, organizerId, update, events, notifier);
        return Map.of(
                "status", status,
                "message", "Event details updated. Followers have been notified of any changes.");
    }

    // ==================== Small helpers ====================

    /** Finds an event and makes sure it belongs to this organizer. */
    private Event findOwnEvent(int eventId, int organizerId) {
        Event event = events.findById(eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));
        if (event.organizerId() != organizerId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only change your own events.");
        }
        return event;
    }

    private static void checkForm(EventSubmission form) {
        if (isBlank(form.title()) || form.title().length() > 255) {
            throw badRequest("Event title is required (max 255 characters).");
        }
        if (form.startTime() == null || form.endTime() == null) {
            throw badRequest("Start and end times are required.");
        }
        if (isBlank(form.venueName())) {
            throw badRequest("Venue name is required.");
        }
        if (isBlank(form.venueAddress())) {
            throw badRequest("Venue address is required.");
        }
        if (isBlank(form.areaName())) {
            throw badRequest("Area is required.");
        }
        if (isBlank(form.categoryName())) {
            throw badRequest("Category is required.");
        }
        if (form.latitude() == null || form.longitude() == null) {
            throw badRequest("Coordinates are required.");
        }
        if (!isValidPosition(form.latitude(), form.longitude())) {
            throw badRequest("Coordinates are not valid (latitude -90 to 90, longitude -180 to 180).");
        }

        // The poster is optional. If there is one, it must be a web link.
        String poster = blankToNull(form.posterUrl());
        if (poster != null && (poster.length() > 2000 || !poster.matches("https?://\\S+"))) {
            throw badRequest("The poster link must be a valid http(s) URL.");
        }
    }

    private static boolean isValidPosition(double lat, double lng) {
        return lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180;
    }

    private static String descriptionOf(EventSubmission form) {
        return form.description() == null ? "" : form.description().trim();
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }

    private static String blankToNull(String text) {
        return isBlank(text) ? null : text.trim();
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
