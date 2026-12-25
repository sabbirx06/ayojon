package com.ayojon.model;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlannerRepositoryTests {
    private JdbcTemplate jdbc;
    private PlannerRepository repository;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        repository = new PlannerRepository(jdbc);
    }

    @Test
    void isInPlannerAndFindPlannedEventsUseParameterizedQueries() {
        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq(7), eq(12))).thenReturn(true);
        assertTrue(repository.isInPlanner(7, 12));

        repository.findPlannedEventsByUserId(7);
        verify(jdbc).query(contains("FROM itinerary i"), any(RowMapper.class), eq(7), eq(100));
    }

    @Test
    void addEventCreatesDefaultItineraryWhenMissingAndInsertsItem() {
        LocalDateTime start = LocalDateTime.of(2026, 11, 20, 15, 0);
        LocalDateTime end = LocalDateTime.of(2026, 11, 20, 18, 0);

        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq(7), eq(12))).thenReturn(false);
        when(jdbc.query(contains("SELECT itinerary_id FROM itinerary"), any(RowMapper.class), eq(7)))
                .thenReturn(List.of());
        when(jdbc.queryForObject(contains("INSERT INTO itinerary"), eq(Integer.class),
                eq(7), eq("My Planner"), eq(Date.valueOf(LocalDate.of(2026, 11, 20)))))
                .thenReturn(99);

        assertTrue(repository.addEvent(7, 12, start, end));
        verify(jdbc).update(contains("INSERT INTO itinerary_item"),
                eq(99), eq(12), eq(Timestamp.valueOf(start)), eq(Timestamp.valueOf(end)));
    }

    @Test
    void addEventReusesExistingItineraryAndSkipsDuplicate() {
        LocalDateTime start = LocalDateTime.of(2026, 11, 20, 15, 0);
        LocalDateTime end = LocalDateTime.of(2026, 11, 20, 18, 0);

        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq(7), eq(12))).thenReturn(false);
        when(jdbc.query(contains("SELECT itinerary_id FROM itinerary"), any(RowMapper.class), eq(7)))
                .thenReturn(List.of(42));

        assertTrue(repository.addEvent(7, 12, start, end));
        verify(jdbc, never()).queryForObject(contains("INSERT INTO itinerary"), eq(Integer.class), any(), any(), any());
        verify(jdbc).update(contains("INSERT INTO itinerary_item"),
                eq(42), eq(12), eq(Timestamp.valueOf(start)), eq(Timestamp.valueOf(end)));

        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq(7), eq(12))).thenReturn(true);
        assertFalse(repository.addEvent(7, 12, start, end));
    }

    @Test
    void removeEventDeletesScopedToUserItineraries() {
        when(jdbc.update(contains("DELETE FROM itinerary_item"), eq(12), eq(7))).thenReturn(1);
        assertTrue(repository.removeEvent(7, 12));
        verify(jdbc).update(contains("DELETE FROM itinerary_item"), eq(12), eq(7));
    }

    @Test
    void addEventAcquiresPerUserAdvisoryLockBeforeCheckingOrCreatingItinerary() {
        LocalDateTime start = LocalDateTime.of(2026, 11, 20, 15, 0);
        LocalDateTime end = LocalDateTime.of(2026, 11, 20, 18, 0);

        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq(7), eq(12))).thenReturn(false);
        when(jdbc.query(contains("SELECT itinerary_id FROM itinerary"), any(RowMapper.class), eq(7)))
                .thenReturn(List.of());
        when(jdbc.queryForObject(contains("INSERT INTO itinerary"), eq(Integer.class),
                eq(7), eq("My Planner"), eq(Date.valueOf(LocalDate.of(2026, 11, 20)))))
                .thenReturn(99);

        assertTrue(repository.addEvent(7, 12, start, end));
        var order = inOrder(jdbc);
        order.verify(jdbc).query(eq("SELECT pg_advisory_xact_lock(?, ?)"), any(org.springframework.jdbc.core.ResultSetExtractor.class), eq(2), eq(7));
        order.verify(jdbc).queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq(7), eq(12));
        order.verify(jdbc).query(contains("SELECT itinerary_id FROM itinerary"), any(RowMapper.class), eq(7));
    }
}
