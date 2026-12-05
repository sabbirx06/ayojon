package com.ayojon.model;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Detects changes to an event's time, venue, or status, persists follower notifications,
 * and publishes domain events so connected streams deliver them in real time.
 */
@Service
public class EventChangeNotifier {
    private static final DateTimeFormatter DISPLAY_FMT = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.ENGLISH);

    private final NotificationRepository notifications;
    private final ApplicationEventPublisher publisher;

    public EventChangeNotifier(NotificationRepository notifications, ApplicationEventPublisher publisher) {
        this.notifications = notifications;
        this.publisher = publisher;
    }

    public String describeChanges(Event previous, LocalDateTime newStart, LocalDateTime newEnd,
                                  String newVenueName, String newVenueAddress, String newAreaName,
                                  String newStatus) {
        List<String> changes = new ArrayList<>();

        LocalDateTime oldStart = parseDateTime(previous.startTime());
        LocalDateTime oldEnd = parseDateTime(previous.endTime());
        if (!Objects.equals(oldStart, newStart) || !Objects.equals(oldEnd, newEnd)) {
            changes.add("Time updated to " + formatSchedule(newStart, newEnd));
        }

        boolean venueChanged = !equalsTrimmed(previous.venueName(), newVenueName)
                || !equalsTrimmed(previous.areaName(), newAreaName)
                || (previous.venueAddress() != null && !equalsTrimmed(previous.venueAddress(), newVenueAddress));
        if (venueChanged) {
            changes.add("Venue updated to " + newVenueName + " (" + newAreaName + ")");
        }

        if (newStatus != null && !Objects.equals(previous.status(), newStatus)) {
            changes.add("Status changed from " + previous.status() + " to " + newStatus);
        }

        return String.join("; ", changes);
    }

    public void notifyIfChanged(Event previous, LocalDateTime newStart, LocalDateTime newEnd,
                                String newVenueName, String newVenueAddress, String newAreaName,
                                String newStatus) {
        String summary = describeChanges(previous, newStart, newEnd, newVenueName, newVenueAddress, newAreaName, newStatus);
        if (summary.isEmpty()) {
            return;
        }
        sendToFollowers(previous.eventId(), previous.title(), summary);
    }

    public void notifyStatusChange(Event previous, String newStatus) {
        if (newStatus == null || Objects.equals(previous.status(), newStatus)) {
            return;
        }
        String summary = "Status changed from " + previous.status() + " to " + newStatus;
        sendToFollowers(previous.eventId(), previous.title(), summary);
    }

    private void sendToFollowers(int eventId, String title, String summary) {
        String message = "\"" + title + "\" — " + summary + ".";
        List<Notification> created = notifications.createForEventFollowers(eventId, title, message);
        for (Notification notification : created) {
            publisher.publishEvent(new NotificationCreatedEvent(notification));
        }
    }

    static LocalDateTime parseDateTime(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String normalized = raw.trim().replace(' ', 'T');
        int tzIdx = Math.max(normalized.indexOf('+'), normalized.indexOf('Z'));
        if (tzIdx > 10) normalized = normalized.substring(0, tzIdx);
        return LocalDateTime.parse(normalized);
    }

    private static String formatSchedule(LocalDateTime start, LocalDateTime end) {
        if (start == null) return "updated schedule";
        if (end == null) return start.format(DISPLAY_FMT);
        return start.format(DISPLAY_FMT) + " – " + end.format(DISPLAY_FMT);
    }

    private static boolean equalsTrimmed(String a, String b) {
        String normA = a == null ? "" : a.trim();
        String normB = b == null ? "" : b.trim();
        return normA.equals(normB);
    }
}
