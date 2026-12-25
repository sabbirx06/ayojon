package com.ayojon.controller;

import com.ayojon.model.AdminReview;
import com.ayojon.model.AdminReviewRepository;
import com.ayojon.model.AdminStats;
import com.ayojon.model.DisputeReport;
import com.ayojon.model.DisputeRepository;
import com.ayojon.model.Event;
import com.ayojon.model.EventChangeNotifier;
import com.ayojon.model.EventRepository;
import com.ayojon.model.User;
import com.ayojon.model.UserRepository;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * F18 (Nawshin): the Admin Panel. F7 (Nawshin): the Verified badge.
 * Only users with the ADMIN role can call /api/admin (see SecurityConfig).
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final EventRepository events;
    private final AdminReviewRepository reviews;
    private final UserRepository users;
    private final DisputeRepository disputes;
    private final EventChangeNotifier notifier;

    public AdminController(EventRepository events, AdminReviewRepository reviews, UserRepository users,
                           DisputeRepository disputes, EventChangeNotifier notifier) {
        this.events = events;
        this.reviews = reviews;
        this.users = users;
        this.disputes = disputes;
        this.notifier = notifier;
    }

    // ==================== Lists for the Admin Panel ====================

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
        return findEvent(id);
    }

    @GetMapping("/events/{id}/reviews")
    public List<AdminReview> reviewHistory(@PathVariable int id) {
        findEvent(id);
        return reviews.findByEventId(id);
    }

    @GetMapping("/users")
    public List<User> allUsers() {
        return users.findAll();
    }

    // ==================== F18 approve, reject or ask for changes ====================

    public record ReviewDecision(String decision, String note) {
    }

    @PostMapping("/events/{id}/review")
    public Map<String, String> reviewEvent(@PathVariable int id, @RequestBody ReviewDecision request,
                                           Principal principal) {
        int adminId = CurrentUser.findId(principal, users);
        Event event = findEvent(id);
        if (!event.status().equals("DRAFT")) {
            throw badRequest("Only pending events can be reviewed.");
        }

        String decision = request.decision();
        if (decision == null || decision.isBlank()) {
            throw badRequest("Decision is required.");
        }
        String note = request.note() == null || request.note().isBlank() ? null : request.note().trim();

        return switch (decision) {
            case "APPROVED" -> approve(event, adminId, note);
            case "REJECTED" -> reject(event, adminId, note);
            case "REVISION_REQUESTED" -> requestRevision(event, adminId, note);
            default -> throw badRequest("Decision must be APPROVED, REJECTED, or REVISION_REQUESTED.");
        };
    }

    private Map<String, String> approve(Event event, int adminId, String note) {
        events.updateStatus(event.eventId(), "PUBLISHED");
        reviews.create(event.eventId(), adminId, "APPROVED", note);
        notifier.notifyStatusChange(event, "PUBLISHED");
        return Map.of("message", "Event approved and published.");
    }

    /** The database has no REJECTED status for events, so a rejected event is saved as CANCELLED. */
    private Map<String, String> reject(Event event, int adminId, String note) {
        if (note == null) {
            throw badRequest("A note is required when rejecting.");
        }
        events.updateStatus(event.eventId(), "CANCELLED");
        reviews.create(event.eventId(), adminId, "REJECTED", note);
        notifier.notifyStatusChange(event, "CANCELLED");
        return Map.of("message", "Event rejected.");
    }

    /** The event stays a DRAFT. "[REVISION]" at the start of the note marks it as a request for changes. */
    private Map<String, String> requestRevision(Event event, int adminId, String note) {
        if (note == null) {
            throw badRequest("A note is required when requesting revisions.");
        }
        reviews.create(event.eventId(), adminId, "REJECTED", "[REVISION] " + note);
        return Map.of("message", "Revision requested. The organizer will see your feedback.");
    }

    // ==================== F7 Verified badge ====================

    public record VerificationDecision(Boolean verified) {
    }

    @PostMapping("/events/{id}/verify")
    public Map<String, Object> verifyEvent(@PathVariable int id,
                                           @RequestBody VerificationDecision request,
                                           Principal principal) {
        CurrentUser.find(principal, users);
        findEvent(id);
        if (request.verified() == null) {
            throw badRequest("Verification choice (yes or no) is required.");
        }

        boolean verified = request.verified();
        events.updateVerification(id, verified);
        String message = verified ? "Event marked as Verified." : "Event marked as Not verified.";
        return Map.of("verified", verified, "message", message);
    }

    // ==================== F17 an admin can also change a published event ====================

    @PutMapping("/events/{id}/details")
    public Map<String, String> updateEventDetails(
            @PathVariable int id,
            @RequestBody EventUpdateSupport.LiveEventUpdate update,
            Principal principal) {
        int adminId = CurrentUser.findId(principal, users);
        Event event = findEvent(id);
        if (event.status().equals("DRAFT")) {
            throw badRequest("Draft events must be reviewed before live updates.");
        }

        String status = EventUpdateSupport.applyPublishedUpdate(event, adminId, update, events, notifier);
        return Map.of(
                "status", status,
                "message", "Event details updated. Followers have been notified of any changes.");
    }

    // ==================== F14 (Nora) reports from users ====================

    public record DisputeStatusUpdate(String status) {
    }

    @GetMapping("/disputes")
    public List<DisputeReport> allDisputes() {
        return disputes.findAll();
    }

    @PostMapping("/disputes/{id}/status")
    public Map<String, String> updateDisputeStatus(@PathVariable int id,
                                                   @RequestBody DisputeStatusUpdate request) {
        String status = request.status() == null ? "" : request.status();
        if (!List.of("UNDER_REVIEW", "RESOLVED", "DISMISSED").contains(status)) {
            throw badRequest("Invalid dispute status.");
        }
        disputes.updateStatus(id, status);
        return Map.of("message", "Dispute report marked as " + status);
    }

    // ==================== Small helpers ====================

    private Event findEvent(int id) {
        return events.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
