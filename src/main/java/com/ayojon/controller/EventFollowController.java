package com.ayojon.controller;

import com.ayojon.model.EventFollowRepository;
import com.ayojon.model.EventRepository;
import com.ayojon.model.FollowedEvent;
import com.ayojon.model.UserRepository;
import java.security.Principal;
import java.util.List;
import java.util.Map;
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
 * Handles event follow subscriptions for authenticated users (/api/events/{id}/follow, /api/events/following).
 */
@RestController
@RequestMapping("/api/events")
public class EventFollowController {
    private static final Logger log = LoggerFactory.getLogger(EventFollowController.class);

    private final EventFollowRepository follows;
    private final EventRepository events;
    private final UserRepository users;

    public EventFollowController(EventFollowRepository follows, EventRepository events, UserRepository users) {
        this.follows = follows;
        this.events = events;
        this.users = users;
    }

    @GetMapping("/following")
    public List<FollowedEvent> following(Principal principal) {
        return follows.findFollowedByUserId(currentUserId(principal));
    }

    @GetMapping("/{id:\\d+}/follow")
    public Map<String, Object> status(@PathVariable int id, Principal principal) {
        validateEventId(id);
        int userId = currentUserId(principal);
        return Map.of(
                "following", follows.isFollowing(userId, id),
                "followerCount", follows.countFollowers(id));
    }

    @PostMapping("/{id:\\d+}/follow")
    public Map<String, Object> follow(@PathVariable int id, Principal principal) {
        validateEventId(id);
        int userId = currentUserId(principal);
        events.findPublicById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This event could not be found."));
        follows.follow(userId, id);
        return Map.of(
                "following", true,
                "followerCount", follows.countFollowers(id),
                "message", "You are now following this event for live updates.");
    }

    @DeleteMapping("/{id:\\d+}/follow")
    public Map<String, Object> unfollow(@PathVariable int id, Principal principal) {
        validateEventId(id);
        int userId = currentUserId(principal);
        follows.unfollow(userId, id);
        return Map.of(
                "following", false,
                "followerCount", follows.countFollowers(id),
                "message", "You unfollowed this event.");
    }

    private int currentUserId(Principal principal) {
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists."))
                .id();
    }

    private void validateEventId(int id) {
        if (id <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A positive eventId is required.");
        }
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, String>> missingReference(DataIntegrityViolationException ex) {
        return ResponseEntity.badRequest().body(Map.of("message", "The user or event no longer exists."));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> databaseError(DataAccessException ex) {
        log.error("Event follow database operation failed", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "Follow service unavailable. Ensure the event_follow table exists in PostgreSQL."));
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
