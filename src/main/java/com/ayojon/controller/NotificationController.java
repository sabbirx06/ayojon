package com.ayojon.controller;

import com.ayojon.model.Notification;
import com.ayojon.model.NotificationCreatedEvent;
import com.ayojon.model.NotificationRepository;
import com.ayojon.model.UserRepository;
import java.io.IOException;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Handles user notifications and real-time Server-Sent Events (SSE) delivery (/api/notifications).
 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {
    private static final Logger log = LoggerFactory.getLogger(NotificationController.class);
    private static final long STREAM_TIMEOUT_MS = 30L * 60L * 1000L;

    private final NotificationRepository notifications;
    private final UserRepository users;
    private final ConcurrentHashMap<Integer, CopyOnWriteArrayList<SseEmitter>> streams = new ConcurrentHashMap<>();

    public NotificationController(NotificationRepository notifications, UserRepository users) {
        this.notifications = notifications;
        this.users = users;
    }

    @GetMapping
    public List<Notification> list(Principal principal) {
        return notifications.findByUserId(currentUserId(principal));
    }

    @GetMapping("/unread-count")
    public Map<String, Integer> unreadCount(Principal principal) {
        return Map.of("unreadCount", notifications.countUnread(currentUserId(principal)));
    }

    @PostMapping("/{id:\\d+}/read")
    public Map<String, Integer> markRead(@PathVariable int id, Principal principal) {
        int userId = currentUserId(principal);
        if (!notifications.markAsRead(id, userId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found.");
        }
        return Map.of("unreadCount", notifications.countUnread(userId));
    }

    @PostMapping("/read-all")
    public Map<String, Integer> markAllRead(Principal principal) {
        int userId = currentUserId(principal);
        notifications.markAllAsRead(userId);
        return Map.of("unreadCount", 0);
    }

    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(Principal principal) {
        int userId = currentUserId(principal);
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);
        streams.computeIfAbsent(userId, ignored -> new CopyOnWriteArrayList<>()).add(emitter);

        Runnable cleanup = () -> removeEmitter(userId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(() -> {
            emitter.complete();
            cleanup.run();
        });
        emitter.onError(ex -> cleanup.run());

        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(Map.of("unreadCount", notifications.countUnread(userId))));
        } catch (IOException ex) {
            cleanup.run();
        }
        return emitter;
    }

    @EventListener
    public void onNotificationCreated(NotificationCreatedEvent event) {
        Notification notification = event.notification();
        CopyOnWriteArrayList<SseEmitter> userStreams = streams.get(notification.userId());
        if (userStreams == null || userStreams.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : userStreams) {
            try {
                emitter.send(SseEmitter.event()
                        .id(String.valueOf(notification.id()))
                        .name("notification")
                        .data(notification));
            } catch (IOException | IllegalStateException ex) {
                removeEmitter(notification.userId(), emitter);
            }
        }
    }

    private void removeEmitter(int userId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> userStreams = streams.get(userId);
        if (userStreams != null) {
            userStreams.remove(emitter);
            if (userStreams.isEmpty()) {
                streams.remove(userId, userStreams);
            }
        }
    }

    private int currentUserId(Principal principal) {
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists."))
                .id();
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> databaseError(DataAccessException ex) {
        log.error("Notification database operation failed", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "Notifications unavailable. Ensure the notification table exists in PostgreSQL."));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> error(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode())
                .body(Map.of("message", ex.getReason() == null ? "Request could not be completed." : ex.getReason()));
    }
}
