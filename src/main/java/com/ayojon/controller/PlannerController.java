package com.ayojon.controller;

import com.ayojon.model.EventDetails;
import com.ayojon.model.EventRepository;
import com.ayojon.model.PlannerOverlap;
import com.ayojon.model.PlannerRepository;
import com.ayojon.model.PlannerSchedule;
import com.ayojon.model.PlannerSummary;
import com.ayojon.model.UserRepository;
import java.security.Principal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Handles adding/removing events in a user's planner and detecting overlapping timestamps (/api/planner).
 */
@RestController
@RequestMapping("/api/planner")
public class PlannerController {
    private static final Logger log = LoggerFactory.getLogger(PlannerController.class);

    private final PlannerRepository planner;
    private final EventRepository events;
    private final UserRepository users;

    public PlannerController(PlannerRepository planner, EventRepository events, UserRepository users) {
        this.planner = planner;
        this.events = events;
        this.users = users;
    }

    public record PlannerActionResponse(
            boolean inPlanner,
            boolean added,
            boolean hasOverlap,
            String message,
            List<PlannerOverlap> eventOverlaps,
            PlannerSummary planner) {}

    @GetMapping
    public PlannerSummary summary(Principal principal) {
        int userId = currentUserId(principal);
        return PlannerSchedule.summarize(planner.findPlannedEventsByUserId(userId));
    }

    @GetMapping("/events/{eventId:\\d+}")
    public Map<String, Object> status(@PathVariable int eventId, Principal principal) {
        validateEventId(eventId);
        int userId = currentUserId(principal);
        return Map.of("inPlanner", planner.isInPlanner(userId, eventId));
    }

    @PostMapping("/events/{eventId:\\d+}")
    public PlannerActionResponse addEvent(@PathVariable int eventId, Principal principal) {
        validateEventId(eventId);
        int userId = currentUserId(principal);
        EventDetails event = events.findPublicById(eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This event could not be found."));

        boolean added = planner.addEvent(userId, eventId, event.startTime(), event.endTime());
        PlannerSummary summary = PlannerSchedule.summarize(planner.findPlannedEventsByUserId(userId));
        List<PlannerOverlap> eventOverlaps = overlapsForEvent(summary.overlaps(), eventId);

        String message = buildAddMessage(added, eventId, eventOverlaps);
        return new PlannerActionResponse(true, added, !eventOverlaps.isEmpty(), message, eventOverlaps, summary);
    }

    @DeleteMapping("/events/{eventId:\\d+}")
    public PlannerActionResponse removeEvent(@PathVariable int eventId, Principal principal) {
        validateEventId(eventId);
        int userId = currentUserId(principal);
        boolean removed = planner.removeEvent(userId, eventId);
        PlannerSummary summary = PlannerSchedule.summarize(planner.findPlannedEventsByUserId(userId));
        String message = removed ? "Removed from your planner." : "This event was not in your planner.";
        return new PlannerActionResponse(false, false, !summary.overlaps().isEmpty(), message, List.of(), summary);
    }

    private List<PlannerOverlap> overlapsForEvent(List<PlannerOverlap> overlaps, int eventId) {
        return overlaps.stream()
                .filter(o -> o.firstEventId() == eventId || o.secondEventId() == eventId)
                .toList();
    }

    private String buildAddMessage(boolean added, int eventId, List<PlannerOverlap> eventOverlaps) {
        if (eventOverlaps.isEmpty()) {
            return added ? "Added to your planner." : "This event is already in your planner.";
        }
        Set<String> conflictingTitles = new LinkedHashSet<>();
        for (PlannerOverlap overlap : eventOverlaps) {
            conflictingTitles.add(overlap.firstEventId() == eventId
                    ? overlap.secondEventTitle()
                    : overlap.firstEventTitle());
        }
        String joined = String.join(", ", conflictingTitles);
        return added
                ? "Added to your planner. Time overlap detected with: " + joined + "."
                : "Already in your planner. Time overlap detected with: " + joined + ".";
    }

    private int currentUserId(Principal principal) {
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists."))
                .id();
    }

    private void validateEventId(int eventId) {
        if (eventId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A positive eventId is required.");
        }
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, String>> missingReference() {
        return ResponseEntity.badRequest().body(Map.of("message", "The user or event no longer exists."));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> databaseError(DataAccessException ex) {
        log.error("Planner database operation failed", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "Planner service unavailable. Ensure the itinerary and itinerary_item tables exist in PostgreSQL."));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> error(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode())
                .body(Map.of("message", ex.getReason() == null ? "Request could not be completed." : ex.getReason()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> invalidValue(MethodArgumentTypeMismatchException ex) {
        return ResponseEntity.badRequest().body(Map.of("message", "The value for " + ex.getName() + " is not valid."));
    }
}
