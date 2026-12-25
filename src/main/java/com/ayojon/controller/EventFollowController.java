package com.ayojon.controller;

import com.ayojon.model.EventFollowRepository;
import com.ayojon.model.EventRepository;
import com.ayojon.model.FollowedEvent;
import com.ayojon.model.UserRepository;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** F12 (Nawshin): follow an event to get a notification when it changes. */
@RestController
@RequestMapping("/api/events")
public class EventFollowController {

    private final EventFollowRepository follows;
    private final EventRepository events;
    private final UserRepository users;

    public EventFollowController(EventFollowRepository follows, EventRepository events, UserRepository users) {
        this.follows = follows;
        this.events = events;
        this.users = users;
    }

    /** The events this user follows. */
    @GetMapping("/following")
    public List<FollowedEvent> following(Principal principal) {
        return follows.findFollowedByUserId(CurrentUser.findId(principal, users));
    }

    @GetMapping("/{id:\\d+}/follow")
    public Map<String, Object> status(@PathVariable int id, Principal principal) {
        checkEventId(id);
        int userId = CurrentUser.findId(principal, users);
        return Map.of(
                "following", follows.isFollowing(userId, id),
                "followerCount", follows.countFollowers(id));
    }

    @PostMapping("/{id:\\d+}/follow")
    public Map<String, Object> follow(@PathVariable int id, Principal principal) {
        checkEventId(id);
        int userId = CurrentUser.findId(principal, users);
        events.findPublicById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "This event could not be found."));
        follows.follow(userId, id);
        return Map.of(
                "following", true,
                "followerCount", follows.countFollowers(id),
                "message", "You are now following this event for live updates.");
    }

    @DeleteMapping("/{id:\\d+}/follow")
    public Map<String, Object> unfollow(@PathVariable int id, Principal principal) {
        checkEventId(id);
        int userId = CurrentUser.findId(principal, users);
        follows.unfollow(userId, id);
        return Map.of(
                "following", false,
                "followerCount", follows.countFollowers(id),
                "message", "You unfollowed this event.");
    }

    private static void checkEventId(int id) {
        if (id <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A positive eventId is required.");
        }
    }
}
