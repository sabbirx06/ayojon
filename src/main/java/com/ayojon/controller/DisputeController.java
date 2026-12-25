package com.ayojon.controller;

import com.ayojon.model.DisputeReason;
import com.ayojon.model.DisputeReport;
import com.ayojon.model.DisputeRepository;
import com.ayojon.model.EventRepository;
import com.ayojon.model.User;
import com.ayojon.model.UserRepository;
import java.security.Principal;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * F14 (Nora): a user reports a fake or wrong event.
 * Admins see and close the reports in the Admin Panel (AdminController).
 */
@RestController
@RequestMapping("/api/disputes")
public class DisputeController {

    static final int MIN_DETAILS_LENGTH = 10;
    static final int MAX_DETAILS_LENGTH = 1000;
    /** At most this many reports per user per 24 hours, so the admin queue cannot be flooded. */
    static final int MAX_REPORTS_PER_DAY = 10;
    static final String DUPLICATE = "You already have an open report for this event. An admin will review it soon.";

    private final DisputeRepository disputes;
    private final EventRepository events;
    private final UserRepository users;

    public DisputeController(DisputeRepository disputes, EventRepository events, UserRepository users) {
        this.disputes = disputes;
        this.events = events;
        this.users = users;
    }

    public record DisputeRequest(Integer eventId, String reason, String details) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> submit(@RequestBody DisputeRequest request, Principal principal) {
        User user = CurrentUser.find(principal, users);
        if (request.eventId() == null || request.eventId() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the event you want to report.");
        }
        int eventId = request.eventId();
        DisputeReason reason = DisputeReason.fromCode(request.reason())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "Choose a reason for your report."));
        String details = request.details() == null ? "" : request.details().trim();
        if (details.length() < MIN_DETAILS_LENGTH || details.length() > MAX_DETAILS_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Please describe the problem in "
                            + MIN_DETAILS_LENGTH + "-" + MAX_DETAILS_LENGTH + " characters.");
        }

        checkMayReport(user, eventId);
        int reportId = save(user, eventId, reason, details);

        return Map.of(
                "reportId", reportId,
                "status", "PENDING",
                "message", "Thank you. Your report was sent to the Ayojon admins for review.");
    }

    /** The event must be public and not your own, and there is a limit on how much you can report. */
    private void checkMayReport(User user, int eventId) {
        if (events.findPublicById(eventId).isEmpty() && events.findCancelledById(eventId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "This event could not be found.");
        }
        if (events.findOrganizerId(eventId).equals(Optional.of(user.id()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can't report your own listing.");
        }
        if (disputes.hasOpenReport(user.id(), eventId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, DUPLICATE);
        }
        if (disputes.countSince(user.id(), 24) >= MAX_REPORTS_PER_DAY) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "You have sent a lot of reports today. Please try again tomorrow.");
        }
    }

    private int save(User user, int eventId, DisputeReason reason, String details) {
        try {
            return disputes.create(user.id(), eventId, reason.label(), details);
        } catch (DataIntegrityViolationException error) {
            // Two clicks at the same moment: the database allows only one open report per event.
            throw new ResponseStatusException(HttpStatus.CONFLICT, DUPLICATE);
        }
    }

    /** The user's own reports, newest first. */
    @GetMapping("/mine")
    public List<DisputeReport> mine(Principal principal) {
        return disputes.findByReporter(CurrentUser.find(principal, users).id());
    }
}
