package com.ayojon.controller;

import com.ayojon.model.CollectionRepository;
import com.ayojon.model.EventCollection;
import com.ayojon.model.SavedEvent;
import com.ayojon.model.UserRepository;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/*
 * F9 collections and wishlists. Every URL needs a login (see SecurityConfig: anyRequest().authenticated()).
 * A user can only change their own collections; someone else's collection answers 404, the same as a
 * missing one. Another user's collection can be viewed only if it is public, and never changed.
 */
@RestController
@RequestMapping("/api/collections")
public class CollectionController {
    static final int MAX_NAME_LENGTH = 100;
    static final int MAX_COLLECTIONS = 50;
    static final String NOT_FOUND = "This collection could not be found.";
    static final String EVENT_NOT_FOUND = "This event could not be found.";

    private final CollectionRepository collections;
    private final UserRepository users;

    public CollectionController(CollectionRepository collections, UserRepository users) {
        this.collections = collections;
        this.users = users;
    }

    public record CollectionRequest(String name, Boolean isPrivate) {}

    /** One collection page: its details, whose it is, and its events. */
    public record CollectionPage(EventCollection collection, String ownerName, boolean owner, List<SavedEvent> events) {}

    /** Which of the user's collections hold one saved event. */
    public record SavedEventRef(int eventId, List<Integer> collectionIds) {}

    // ---------------------------------------------------------------- collections

    /** The wishlist first (created on first visit), then custom collections. */
    @GetMapping
    public List<EventCollection> list(Principal principal) {
        int userId = currentUserId(principal);
        collections.wishlistId(userId);
        return collections.findByUser(userId);
    }

    @PostMapping
    @Transactional
    @ResponseStatus(HttpStatus.CREATED)
    public EventCollection create(@RequestBody CollectionRequest request, Principal principal) {
        int userId = currentUserId(principal);
        String name = validName(request.name());
        collections.lockUser(userId);
        collections.wishlistId(userId); // so "Wishlist" stays the oldest collection with that name
        if (collections.countByUser(userId) >= MAX_COLLECTIONS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You can have at most " + MAX_COLLECTIONS + " collections.");
        }
        if (collections.nameTaken(userId, name, 0)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have a collection with this name.");
        }
        int id = collections.create(userId, name, Boolean.TRUE.equals(request.isPrivate()));
        return collections.findOwned(userId, id).orElseThrow();
    }

    @GetMapping("/{id:\\d+}")
    public CollectionPage view(@PathVariable int id, Principal principal) {
        int userId = currentUserId(principal);
        var shared = collections.findViewable(userId, id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, NOT_FOUND));
        return new CollectionPage(shared.collection(), shared.ownerName(), shared.owner(), collections.eventsIn(id));
    }

    @PutMapping("/{id:\\d+}")
    @Transactional
    public EventCollection update(@PathVariable int id, @RequestBody CollectionRequest request, Principal principal) {
        int userId = currentUserId(principal);
        collections.lockUser(userId);
        EventCollection existing = owned(userId, id);
        if (existing.wishlist()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Your wishlist is always private and can't be renamed.");
        }
        String name = validName(request.name());
        if (collections.nameTaken(userId, name, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have a collection with this name.");
        }
        boolean isPrivate = request.isPrivate() == null ? existing.isPrivate() : request.isPrivate();
        if (!collections.update(userId, id, name, isPrivate)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, NOT_FOUND);
        }
        return owned(userId, id);
    }

    @DeleteMapping("/{id:\\d+}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable int id, Principal principal) {
        int userId = currentUserId(principal);
        if (owned(userId, id).wishlist()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Your wishlist can't be deleted.");
        }
        collections.delete(userId, id);
    }

    // ---------------------------------------------------------------- saved events

    /** Every event the user saved, with the collections it is in. */
    @GetMapping("/saved-events")
    public List<SavedEventRef> savedEvents(Principal principal) {
        return collections.savedEvents(currentUserId(principal)).entrySet().stream()
                .map(entry -> new SavedEventRef(entry.getKey(), entry.getValue())).toList();
    }

    /** Saves a published event; saving it again changes nothing. */
    @PutMapping("/{id:\\d+}/events/{eventId:\\d+}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addEvent(@PathVariable int id, @PathVariable int eventId, Principal principal) {
        int userId = currentUserId(principal);
        owned(userId, id);
        save(id, eventId);
    }

    @DeleteMapping("/{id:\\d+}/events/{eventId:\\d+}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeEvent(@PathVariable int id, @PathVariable int eventId, Principal principal) {
        int userId = currentUserId(principal);
        owned(userId, id);
        collections.removeEvent(id, eventId);
    }

    /** The ♡ Bookmark buttons: save to / remove from the wishlist without knowing its id. */
    @PutMapping("/wishlist/events/{eventId:\\d+}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void bookmark(@PathVariable int eventId, Principal principal) {
        save(collections.wishlistId(currentUserId(principal)), eventId);
    }

    @DeleteMapping("/wishlist/events/{eventId:\\d+}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unbookmark(@PathVariable int eventId, Principal principal) {
        collections.removeEvent(collections.wishlistId(currentUserId(principal)), eventId);
    }

    // ---------------------------------------------------------------- helpers

    private void save(int collectionId, int eventId) {
        if (!collections.isSaveable(eventId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, EVENT_NOT_FOUND);
        }
        collections.addEvent(collectionId, eventId);
    }

    private EventCollection owned(int userId, int collectionId) {
        return collections.findOwned(userId, collectionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, NOT_FOUND));
    }

    private static String validName(String value) {
        String name = value == null ? "" : value.trim().replaceAll("\\s+", " ");
        if (name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give the collection a name.");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Collection names can be at most " + MAX_NAME_LENGTH + " characters.");
        }
        if (name.equalsIgnoreCase(CollectionRepository.WISHLIST)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "\"" + CollectionRepository.WISHLIST + "\" is the name of your saved-events list. Choose another name.");
        }
        return name;
    }

    private int currentUserId(Principal principal) {
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists."))
                .id();
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> error(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode())
                .body(Map.of("message", ex.getReason() == null ? "Request could not be completed." : ex.getReason()));
    }
}
