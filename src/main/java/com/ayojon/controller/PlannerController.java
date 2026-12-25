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
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * F10 (Tasnia): the planner. F11 (Nawshin): the warning when two planned events overlap.
 * PlannerSchedule finds the overlaps.
 */
@RestController
@RequestMapping("/api/planner")
public class PlannerController {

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
        int userId = CurrentUser.findId(principal, users);
        return PlannerSchedule.summarize(planner.findPlannedEventsByUserId(userId));
    }

    @GetMapping("/events/{eventId:\\d+}")
    public Map<String, Object> status(@PathVariable int eventId, Principal principal) {
        validateEventId(eventId);
        int userId = CurrentUser.findId(principal, users);
        return Map.of("inPlanner", planner.isInPlanner(userId, eventId));
    }

    @PostMapping("/events/{eventId:\\d+}")
    public PlannerActionResponse addEvent(@PathVariable int eventId, Principal principal) {
        validateEventId(eventId);
        int userId = CurrentUser.findId(principal, users);
        EventDetails event = events.findPublicById(eventId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "This event could not be found."));

        boolean added = planner.addEvent(userId, eventId, event.startTime(), event.endTime());
        PlannerSummary summary = PlannerSchedule.summarize(planner.findPlannedEventsByUserId(userId));
        List<PlannerOverlap> eventOverlaps = overlapsForEvent(summary.overlaps(), eventId);

        String message = buildAddMessage(added, eventId, eventOverlaps);
        return new PlannerActionResponse(true, added, !eventOverlaps.isEmpty(), message, eventOverlaps, summary);
    }

    @DeleteMapping("/events/{eventId:\\d+}")
    public PlannerActionResponse removeEvent(@PathVariable int eventId, Principal principal) {
        validateEventId(eventId);
        int userId = CurrentUser.findId(principal, users);
        boolean removed = planner.removeEvent(userId, eventId);
        PlannerSummary summary = PlannerSchedule.summarize(planner.findPlannedEventsByUserId(userId));
        String message = removed ? "Removed from your planner." : "This event was not in your planner.";
        return new PlannerActionResponse(false, false, !summary.overlaps().isEmpty(), message, List.of(), summary);
    }

    private List<PlannerOverlap> overlapsForEvent(List<PlannerOverlap> overlaps, int eventId) {
        return overlaps.stream()
                .filter(overlap -> overlap.firstEventId() == eventId || overlap.secondEventId() == eventId)
                .toList();
    }

    private String buildAddMessage(boolean added, int eventId, List<PlannerOverlap> eventOverlaps) {
        if (eventOverlaps.isEmpty()) {
            return added ? "Added to your planner." : "This event is already in your planner.";
        }
        // A Set keeps each title only once.
        Set<String> conflictingTitles = new LinkedHashSet<>();
        for (PlannerOverlap overlap : eventOverlaps) {
            conflictingTitles.add(overlap.firstEventId() == eventId
                    ? overlap.secondEventTitle()
                    : overlap.firstEventTitle());
        }
        String start = added ? "Added to your planner." : "Already in your planner.";
        return start + " Time overlap detected with: " + String.join(", ", conflictingTitles) + ".";
    }

    private void validateEventId(int eventId) {
        if (eventId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A positive eventId is required.");
        }
    }
}
