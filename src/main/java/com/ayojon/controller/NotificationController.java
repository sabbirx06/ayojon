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
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * F12 (Nawshin): the user's notifications, and the live connection that delivers new ones.
 *
 * How the live part works: the page opens one connection to /stream and keeps it open.
 * When something changes, the server writes to that connection, so the page needs no refresh.
 * This is called Server-Sent Events (SSE), and one open connection is an SseEmitter.
 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private static final long THIRTY_MINUTES = 30 * 60 * 1000;

    private final NotificationRepository notifications;
    private final UserRepository users;

    // The open connections of each user (one user can have several tabs open).
    // These two types are safe when many requests use them at the same time.
    private final Map<Integer, List<SseEmitter>> connections = new ConcurrentHashMap<>();

    public NotificationController(NotificationRepository notifications, UserRepository users) {
        this.notifications = notifications;
        this.users = users;
    }

    // ==================== The list ====================

    @GetMapping
    public List<Notification> list(Principal principal) {
        return notifications.findByUserId(CurrentUser.findId(principal, users));
    }

    @PostMapping("/{id:\\d+}/read")
    public Map<String, Integer> markRead(@PathVariable int id, Principal principal) {
        int userId = CurrentUser.findId(principal, users);
        if (!notifications.markAsRead(id, userId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found.");
        }
        return Map.of("unreadCount", notifications.countUnread(userId));
    }

    @PostMapping("/read-all")
    public Map<String, Integer> markAllRead(Principal principal) {
        int userId = CurrentUser.findId(principal, users);
        notifications.markAllAsRead(userId);
        return Map.of("unreadCount", 0);
    }

    // ==================== The live connection ====================

    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(Principal principal) {
        int userId = CurrentUser.findId(principal, users);
        SseEmitter emitter = new SseEmitter(THIRTY_MINUTES);
        connections.computeIfAbsent(userId, id -> new CopyOnWriteArrayList<>()).add(emitter);

        // Forget the connection when the user closes the page.
        Runnable cleanup = () -> removeConnection(userId, emitter);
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

    /** Runs when EventChangeNotifier creates a notification. Sends it to every open tab of that user. */
    @EventListener
    public void onNotificationCreated(NotificationCreatedEvent event) {
        Notification notification = event.notification();
        List<SseEmitter> openTabs = connections.getOrDefault(notification.userId(), List.of());
        for (SseEmitter emitter : openTabs) {
            try {
                emitter.send(SseEmitter.event()
                        .id(String.valueOf(notification.id()))
                        .name("notification")
                        .data(notification));
            } catch (IOException | IllegalStateException ex) {
                removeConnection(notification.userId(), emitter);
            }
        }
    }

    private void removeConnection(int userId, SseEmitter emitter) {
        connections.get(userId).remove(emitter);
    }
}
