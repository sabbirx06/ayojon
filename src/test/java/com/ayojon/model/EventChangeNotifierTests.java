package com.ayojon.model;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EventChangeNotifierTests {
    private NotificationRepository notifications;
    private ApplicationEventPublisher publisher;
    private EventChangeNotifier notifier;

    @BeforeEach
    void setUp() {
        notifications = mock(NotificationRepository.class);
        publisher = mock(ApplicationEventPublisher.class);
        notifier = new EventChangeNotifier(notifications, publisher);
    }

    @Test
    void detectsTimeVenueAndStatusChangesAndPublishesRealTimeEvents() {
        var existing = new Event(5, 10, "Org", "Music", "Old Venue", "Banani",
                "Acoustic Night", "Desc", "2026-11-20 18:00:00", "2026-11-20 21:00:00",
                null, "PUBLISHED", "2026-11-01 10:00:00", "APPROVED", null, null,
                "Old Address", 23.8, 90.4, true);

        var created = List.of(
                new Notification(1, 7, 5, "Acoustic Night", "msg", false, LocalDateTime.now()),
                new Notification(2, 8, 5, "Acoustic Night", "msg", false, LocalDateTime.now()));
        when(notifications.createForEventFollowers(eq(5), eq("Acoustic Night"), anyString())).thenReturn(created);

        notifier.notifyIfChanged(
                existing,
                LocalDateTime.of(2026, 11, 21, 19, 0),
                LocalDateTime.of(2026, 11, 21, 22, 0),
                "New Venue",
                "New Address",
                "Gulshan",
                "CANCELLED");

        ArgumentCaptor<String> messageCaptor = ArgumentCaptor.forClass(String.class);
        verify(notifications).createForEventFollowers(eq(5), eq("Acoustic Night"), messageCaptor.capture());
        String msg = messageCaptor.getValue();
        assertTrue(msg.contains("Time updated"));
        assertTrue(msg.contains("Venue updated to New Venue (Gulshan)"));
        assertTrue(msg.contains("Status changed from PUBLISHED to CANCELLED"));

        verify(publisher, times(2)).publishEvent(any(NotificationCreatedEvent.class));
    }

    @Test
    void doesNotNotifyWhenTimeVenueAndStatusAreUnchanged() {
        var existing = new Event(5, 10, "Org", "Music", "Banani Park", "Dhaka",
                "Acoustic Night", "Desc", "2026-11-20T18:00:00", "2026-11-20T21:00:00",
                null, "PUBLISHED", "2026-11-01T10:00:00", "APPROVED", null, null,
                "Road 11", 23.8, 90.4, false);

        notifier.notifyIfChanged(
                existing,
                LocalDateTime.of(2026, 11, 20, 18, 0),
                LocalDateTime.of(2026, 11, 20, 21, 0),
                "Banani Park",
                "Road 11",
                "Dhaka",
                "PUBLISHED");

        verifyNoInteractions(notifications, publisher);
    }
}
