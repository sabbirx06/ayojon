package com.ayojon.controller;

import com.ayojon.model.*;
import java.security.Principal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    private static final Logger log = LoggerFactory.getLogger(AdminController.class);
    private static final List<String> LIVE_STATUSES = List.of("PUBLISHED", "CANCELLED", "COMPLETED");

    private final EventRepository events;
    private final AdminReviewRepository reviews;
    private final UserRepository users;
    private final DisputeRepository disputes;
    private final EventChangeNotifier notifier;

    @Autowired
    public AdminController(EventRepository events, AdminReviewRepository reviews,
                           UserRepository users, DisputeRepository disputes,
                           @Autowired(required = false) EventChangeNotifier notifier) {
        this.events = events;
        this.reviews = reviews;
        this.users = users;
        this.disputes = disputes;
        this.notifier = notifier;
    }

    public record ReviewDecision(String decision, String note) {}

    public record VerificationDecision(Boolean verified, String sourceUrl) {}
    public record EventStatusUpdate(String status, String note) {}
    public record AdminEventUpdate(String startTime, String endTime, String venueName,
                                   String venueAddress, String areaName, Double latitude,
                                   Double longitude, String status) {}
    public record DisputeStatusUpdate(String status) {}

    @GetMapping("/stats")
    public AdminStats stats() {
        return new AdminStats(
                events.countPending(),
                events.count(),
                users.count(),
                disputes.countPending());
    }

    @GetMapping("/events")
    public List<Event> allEvents() {
        return events.findAll();
    }

    @GetMapping("/events/pending")
    public List<Event> pendingEvents() {
        return events.findPendingReview();
    }

    @GetMapping("/events/{id}")
    public Event eventDetail(@PathVariable int id) {
        return events.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));
    }

    @PostMapping("/events/{id}/review")
    public Map<String, String> reviewEvent(@PathVariable int id, @RequestBody ReviewDecision decision,
                                          Principal principal) {
        var admin = users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        var event = events.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));

        if (!"DRAFT".equals(event.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only pending events can be reviewed.");
        }

        String d = decision.decision();
        if (d == null || d.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Decision is required.");
        }

        String note = decision.note() == null ? null : decision.note().trim();
        if (note != null && note.isEmpty()) note = null;

        return switch (d) {
            case "APPROVED" -> {
                events.updateStatus(id, "PUBLISHED");
                reviews.create(id, admin.id(), "APPROVED", note);
                if (notifier != null) {
                    notifier.notifyStatusChange(event, "PUBLISHED");
                }
                yield Map.of("message", "Event approved and published.");
            }
            case "REJECTED" -> {
                if (note == null) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A note is required when rejecting.");
                }
                events.updateStatus(id, "CANCELLED");
                reviews.create(id, admin.id(), "REJECTED", note);
                if (notifier != null) {
                    notifier.notifyStatusChange(event, "CANCELLED");
                }
                yield Map.of("message", "Event rejected.");
            }
            case "REVISION_REQUESTED" -> {
                if (note == null) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A note is required when requesting revisions.");
                }
                reviews.create(id, admin.id(), "REJECTED", "[REVISION] " + note);
                yield Map.of("message", "Revision requested. The organizer will see your feedback.");
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Decision must be APPROVED, REJECTED, or REVISION_REQUESTED.");
        };
    }

    @PostMapping("/events/{id}/verify")
    public Map<String, Object> verifyEvent(@PathVariable int id, @RequestBody VerificationDecision decision,
                                           Principal principal) {
        var admin = users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        events.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));

        if (decision == null || decision.verified() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Verification choice (yes or no) is required.");
        }
        boolean targetVerified = decision.verified();

        sanitizeVerificationSource(decision.sourceUrl());
        events.updateVerification(id, targetVerified);

        return Map.of(
                "verified", targetVerified,
                "message", targetVerified
                        ? "Event marked as Verified."
                        : "Event marked as Not verified.");
    }

    @PostMapping("/events/{id}/status")
    public Map<String, String> updateEventStatus(@PathVariable int id, @RequestBody EventStatusUpdate update,
                                                 Principal principal) {
        var admin = users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        var event = events.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));

        if ("DRAFT".equals(event.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Use event review to approve or reject pending drafts.");
        }
        String newStatus = update.status() == null ? "" : update.status().trim();
        if (!LIVE_STATUSES.contains(newStatus)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Status must be PUBLISHED, CANCELLED, or COMPLETED.");
        }

        if (!newStatus.equals(event.status())) {
            events.updateStatus(id, newStatus);
            events.logChange(id, admin.id(), "Admin changed status from " + event.status() + " to " + newStatus);
            if (notifier != null) {
                notifier.notifyStatusChange(event, newStatus);
            }
        }
        return Map.of("status", newStatus, "message", "Event status updated to " + newStatus + ".");
    }

    @PutMapping("/events/{id}/details")
    public Map<String, String> updateEventDetails(@PathVariable int id,
                                                  @RequestBody EventUpdateSupport.LiveEventUpdate update,
                                                  Principal principal) {
        var admin = users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        var event = events.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));
        if ("DRAFT".equals(event.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Draft events must be reviewed before live updates.");
        }
        String status = EventUpdateSupport.applyPublishedUpdate(event, admin.id(), update, events, notifier);
        return Map.of(
                "status", status,
                "message", "Event details updated. Followers have been notified of any changes.");
    }

    private static String sanitizeVerificationSource(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        if (trimmed.length() > 500 || trimmed.toLowerCase().startsWith("javascript:")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Verification source must be a safe URL or note (max 500 characters).");
        }
        return trimmed;
    }

    @GetMapping("/events/{id}/reviews")
    public List<AdminReview> reviewHistory(@PathVariable int id) {
        events.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));
        return reviews.findByEventId(id);
    }

    @GetMapping("/users")
    public List<User> allUsers() {
        return users.findAll();
    }

    @GetMapping("/disputes")
    public List<DisputeReport> allDisputes() {
        return disputes.findAll();
    }

    @PostMapping("/disputes/{id}/status")
    public Map<String, String> updateDisputeStatus(@PathVariable int id, @RequestBody DisputeStatusUpdate update) {
        if (!List.of("UNDER_REVIEW", "RESOLVED", "DISMISSED").contains(update.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid dispute status.");
        }
        disputes.updateStatus(id, update.status());
        return Map.of("message", "Dispute report marked as " + update.status());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, String>> dataIntegrityError(DataIntegrityViolationException ex) {
        log.error("Admin data integrity error", ex);
        String detail = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : null;
        String message = (detail != null && !detail.isBlank())
                ? "Database constraint error: " + detail
                : "Could not save admin change due to a database constraint.";
        return ResponseEntity.badRequest().body(Map.of("message", message));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> databaseError(DataAccessException ex) {
        log.error("Admin database operation failed", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "Verification service failed while updating the database. Check server logs and database schema."));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> unreadableBody() {
        return ResponseEntity.badRequest().body(Map.of("message", "Invalid request payload."));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> invalidValue(MethodArgumentTypeMismatchException ex) {
        return ResponseEntity.badRequest().body(Map.of("message", "The value for " + ex.getName() + " is not valid."));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> error(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode())
                .body(Map.of("message", ex.getReason() == null ? "Request could not be completed." : ex.getReason()));
    }
}
