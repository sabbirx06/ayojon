package com.ayojon.controller;

import com.ayojon.model.DisputeReason;
import com.ayojon.model.DisputeReport;
import com.ayojon.model.DisputeRepository;
import com.ayojon.model.EventRepository;
import com.ayojon.model.User;
import com.ayojon.model.UserRepository;
import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/*
 * F3 dispute reports (Nora). Every URL needs a login (see SecurityConfig: anyRequest().authenticated()),
 * and POST also needs the CSRF token.
 *
 * POST /api/disputes   { eventId, reason, details }   files a report (status PENDING) for admin review
 * GET  /api/disputes/mine                            the signed-in user's own reports, newest first
 *
 * The admin side (list, resolve, dismiss) already exists in AdminController under /api/admin/disputes.
 * The reporter is always the signed-in account, never taken from the request body.
 */
@RestController
@RequestMapping("/api/disputes")
public class DisputeController {
    private static final Logger log = LoggerFactory.getLogger(DisputeController.class);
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

    public record DisputeRequest(Integer eventId, String reason, String details) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> submit(@RequestBody DisputeRequest request, Principal principal) {
        User user = currentUser(principal);
        if (request == null || request.eventId() == null || request.eventId() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the event you want to report.");
        }
        int eventId = request.eventId();
        DisputeReason reason = DisputeReason.fromCode(request.reason())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a reason for your report."));
        String details = request.details() == null ? "" : request.details().trim();
        if (details.length() < MIN_DETAILS_LENGTH || details.length() > MAX_DETAILS_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Please describe the problem in " + MIN_DETAILS_LENGTH + "–" + MAX_DETAILS_LENGTH + " characters.");
        }

        // Only a listing people can see can be reported: published, or cancelled after it was public.
        // Drafts and admin-rejected events answer 404, the same as a missing event.
        if (events.findPublicById(eventId).isEmpty() && events.findCancelledById(eventId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "This event could not be found.");
        }
        boolean ownListing = events.findOrganizerId(eventId).map(organizerId -> organizerId == user.id()).orElse(false);
        if (ownListing) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can't report your own listing.");
        }
        if (disputes.hasOpenReport(user.id(), eventId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, DUPLICATE);
        }
        if (disputes.countSince(user.id(), 24) >= MAX_REPORTS_PER_DAY) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "You have sent a lot of reports today. Please try again tomorrow.");
        }

        int reportId;
        try {
            reportId = disputes.create(user.id(), eventId, reason.label(), details);
        } catch (DataIntegrityViolationException e) {
            // Two clicks at the same moment: the unique index on open reports (schema.sql) lets only one through.
            throw new ResponseStatusException(HttpStatus.CONFLICT, DUPLICATE);
        }
        Map<String, Object> created = new LinkedHashMap<>();
        created.put("reportId", reportId);
        created.put("status", "PENDING");
        created.put("message", "Thank you. Your report was sent to the Ayojon admins for review.");
        return created;
    }

    @GetMapping("/mine")
    public List<DisputeReport> mine(Principal principal) {
        return disputes.findByReporter(currentUser(principal).id());
    }

    private User currentUser(Principal principal) {
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists."));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> error(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode())
                .body(Map.of("message", ex.getReason() == null ? "Request could not be completed." : ex.getReason()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> unreadableBody() {
        return ResponseEntity.badRequest().body(Map.of("message", "Invalid report."));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> databaseError(DataAccessException ex) {
        log.error("Dispute database operation failed", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "Reports are unavailable right now. Please try again."));
    }
}
