package com.ayojon.controller;

import com.ayojon.model.AttendanceRepository;
import com.ayojon.model.EventRepository;
import com.ayojon.model.Review;
import com.ayojon.model.ReviewRepository;
import com.ayojon.model.ReviewSummary;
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
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Handles numerical ratings and brief written reviews for attended published events
 * under /api/events/{eventId}/reviews.
 */
@RestController
@RequestMapping("/api/events")
public class ReviewController {
    private static final Logger log = LoggerFactory.getLogger(ReviewController.class);
    static final int MAX_REVIEW_LENGTH = 500;

    private final ReviewRepository reviews;
    private final EventRepository events;
    private final AttendanceRepository attendance;
    private final UserRepository users;

    public ReviewController(ReviewRepository reviews, EventRepository events,
                            AttendanceRepository attendance, UserRepository users) {
        this.reviews = reviews;
        this.events = events;
        this.attendance = attendance;
        this.users = users;
    }

    public record CreateReview(Integer rating, String reviewText) {}

    @GetMapping("/{eventId:\\d+}/reviews")
    public ReviewSummary list(@PathVariable int eventId, Principal principal) {
        validateEventId(eventId);
        User user = currentUser(principal);
        requirePublishedEvent(eventId);

        List<Review> list = reviews.findByEventId(eventId);
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (int star = 5; star >= 1; star--) {
            counts.put(star, 0);
        }
        int sum = 0;
        for (Review r : list) {
            sum += r.rating();
            counts.computeIfPresent(r.rating(), (k, v) -> v + 1);
        }
        double average = list.isEmpty() ? 0.0 : Math.round((sum * 10.0) / list.size()) / 10.0;

        boolean checkedIn = attendance.isUserCheckedIn(user.id(), eventId);
        boolean hasReviewed = reviews.hasUserReviewed(user.id(), eventId);
        boolean canReview = checkedIn && !hasReviewed;

        return new ReviewSummary(average, list.size(), counts, canReview, hasReviewed, list);
    }

    @PostMapping("/{eventId:\\d+}/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    public Review publish(@PathVariable int eventId, @RequestBody CreateReview request, Principal principal) {
        validateEventId(eventId);
        User user = currentUser(principal);
        requirePublishedEvent(eventId);

        if (!attendance.isUserCheckedIn(user.id(), eventId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "You can only publish a review after attending (checking in to) this event.");
        }
        if (request == null || request.rating() == null || request.rating() < 1 || request.rating() > 5) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Rating must be an integer between 1 and 5.");
        }
        String text = request.reviewText() == null ? "" : request.reviewText().trim();
        if (text.isEmpty() || text.length() > MAX_REVIEW_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Please write a brief review (1–" + MAX_REVIEW_LENGTH + " characters).");
        }

        return reviews.create(user.id(), eventId, request.rating(), text, user.name())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "You have already reviewed this event."));
    }

    private void requirePublishedEvent(int eventId) {
        events.findPublicById(eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This event could not be found."));
    }

    private User currentUser(Principal principal) {
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists."));
    }

    private void validateEventId(int eventId) {
        if (eventId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A positive eventId is required.");
        }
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

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> unreadableBody() {
        return ResponseEntity.badRequest().body(Map.of("message", "Invalid review payload."));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, String>> missingReference() {
        return ResponseEntity.badRequest().body(Map.of("message", "The user or event no longer exists."));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> databaseError(DataAccessException ex) {
        log.error("Review database operation failed", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "Reviews service unavailable. Ensure the review table exists in PostgreSQL."));
    }
}
