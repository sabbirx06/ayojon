package com.ayojon.model;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationRepositoryTests {
    private JdbcTemplate jdbc;
    private NotificationRepository repository;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        repository = new NotificationRepository(jdbc);
    }

    @Test
    void createForEventFollowersInsertsIntoNotificationFromEventFollow() {
        var sample = new Notification(1, 7, 12, "Jazz Night", "Updated", false, LocalDateTime.now());
        when(jdbc.query(contains("INSERT INTO notification"), any(RowMapper.class), eq(12), eq("Updated"), eq(12)))
                .thenReturn(List.of(sample));

        var created = repository.createForEventFollowers(12, "Jazz Night", "Updated");
        assertEquals(1, created.size());
        assertEquals(7, created.get(0).userId());
    }

    @Test
    void markAsReadChecksRowOwnership() {
        when(jdbc.update(contains("UPDATE notification SET is_read = TRUE"), eq(5), eq(7))).thenReturn(1);
        when(jdbc.update(contains("UPDATE notification SET is_read = TRUE"), eq(9), eq(7))).thenReturn(0);

        assertTrue(repository.markAsRead(5, 7));
        assertFalse(repository.markAsRead(9, 7));
    }
}
