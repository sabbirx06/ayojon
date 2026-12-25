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
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** F15 (Nawshin): star ratings and short reviews. Only people who checked in can write one. */
@RestController
@RequestMapping("/api/events")
public class ReviewController {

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
        User user = CurrentUser.find(principal, users);
        requirePublishedEvent(eventId);

        List<Review> eventReviews = reviews.findByEventId(eventId);
        Map<Integer, Integer> starCounts = countStars(eventReviews);
        double average = averageRating(eventReviews);

        boolean checkedIn = attendance.isUserCheckedIn(user.id(), eventId);
        boolean hasReviewed = reviews.hasUserReviewed(user.id(), eventId);
        boolean canReview = checkedIn && !hasReviewed;

        return new ReviewSummary(
                average, eventReviews.size(), starCounts, canReview, hasReviewed, eventReviews);
    }

    /** How many reviews gave 5 stars, 4 stars, and so on. A LinkedHashMap keeps this order. */
    private static Map<Integer, Integer> countStars(List<Review> eventReviews) {
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (int star = 5; star >= 1; star--) {
            counts.put(star, 0);
        }
        for (Review review : eventReviews) {
            counts.put(review.rating(), counts.get(review.rating()) + 1);
        }
        return counts;
    }

    /** The average with one decimal, for example 4.3. */
    private static double averageRating(List<Review> eventReviews) {
        if (eventReviews.isEmpty()) {
            return 0;
        }
        int sum = 0;
        for (Review review : eventReviews) {
            sum += review.rating();
        }
        double average = (double) sum / eventReviews.size();
        return Math.round(average * 10) / 10.0;
    }

    @PostMapping("/{eventId:\\d+}/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    public Review publish(@PathVariable int eventId, @RequestBody CreateReview request, Principal principal) {
        validateEventId(eventId);
        User user = CurrentUser.find(principal, users);
        requirePublishedEvent(eventId);

        if (!attendance.isUserCheckedIn(user.id(), eventId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "You can only publish a review after attending (checking in to) this event.");
        }
        if (request.rating() == null || request.rating() < 1 || request.rating() > 5) {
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
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "This event could not be found."));
    }

    private static void validateEventId(int eventId) {
        if (eventId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A positive eventId is required.");
        }
    }
}
