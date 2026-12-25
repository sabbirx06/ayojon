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
 * F12 (Nawshin): finds out what changed in an event and tells its followers.
 * Each notification is saved in the database, then NotificationController sends it to the open pages.
 */
@Service
public class EventChangeNotifier {

    private static final DateTimeFormatter DISPLAY_FORMAT =
            DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.ENGLISH);

    private final NotificationRepository notifications;
    private final ApplicationEventPublisher publisher;

    public EventChangeNotifier(NotificationRepository notifications, ApplicationEventPublisher publisher) {
        this.notifications = notifications;
        this.publisher = publisher;
    }

    /** For example "Venue updated to Hall 2 (Banani)". Empty if nothing changed. */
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
        String summary = describeChanges(previous, newStart, newEnd,
                newVenueName, newVenueAddress, newAreaName, newStatus);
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

    /** Reads a database time like "2026-11-20 18:00:00". A time zone at the end is cut off. */
    static LocalDateTime parseDateTime(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String isoText = text.trim().replace(' ', 'T');
        int zoneStart = Math.max(isoText.indexOf('+'), isoText.indexOf('Z'));
        if (zoneStart > 0) {
            isoText = isoText.substring(0, zoneStart);
        }
        return LocalDateTime.parse(isoText);
    }

    private static String formatSchedule(LocalDateTime start, LocalDateTime end) {
        if (start == null) {
            return "updated schedule";
        }
        if (end == null) {
            return start.format(DISPLAY_FORMAT);
        }
        return start.format(DISPLAY_FORMAT) + " – " + end.format(DISPLAY_FORMAT);
    }

    private static boolean equalsTrimmed(String a, String b) {
        String normA = a == null ? "" : a.trim();
        String normB = b == null ? "" : b.trim();
        return normA.equals(normB);
    }
}
