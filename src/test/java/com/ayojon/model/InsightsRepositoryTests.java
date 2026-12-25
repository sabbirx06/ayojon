package com.ayojon.model;

import java.sql.ResultSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InsightsRepositoryTests {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final InsightsRepository repository = new InsightsRepository(jdbc);

    @Test
    void heatmapBindsOnlyCurrentUserAndMapsGroupedEventCoordinatesAndLongCount() throws Exception {
        var row = mock(ResultSet.class);
        when(row.getInt("event_id")).thenReturn(12);
        when(row.getString("title")).thenReturn("Community gathering");
        when(row.getString("area")).thenReturn("Dhanmondi");
        when(row.getDouble("latitude")).thenReturn(23.7465);
        when(row.getDouble("longitude")).thenReturn(90.3760);
        when(row.getLong("check_in_count")).thenReturn(3000000000L);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<HeatmapPoint>>any(), eq(7)))
                .thenAnswer(call -> {
                    String sql = normalize(call.getArgument(0));
                    assertTrue(sql.contains("from attendance a join event e on e.event_id = a.event_id"));
                    assertTrue(sql.contains("where a.user_id = ?"));
                    assertTrue(sql.contains("e.latitude between -90 and 90"));
                    assertTrue(sql.contains("e.longitude between -180 and 180"));
                    assertTrue(sql.contains("count(*) as check_in_count"));
                    assertTrue(sql.contains("group by e.event_id, e.title, e.area, e.latitude, e.longitude"));
                    assertTrue(sql.contains("order by e.event_id"));
                    return List.of(call.<RowMapper<HeatmapPoint>>getArgument(1).mapRow(row, 0));
                });

        assertEquals(List.of(new HeatmapPoint(12, "Community gathering", "Dhanmondi", 23.7465, 90.3760,
                3000000000L)), repository.heatmapForUser(7));
        verify(jdbc).query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<HeatmapPoint>>any(), eq(7));
        verifyNoMoreInteractions(jdbc);
    }

    @Test
    void recommendationsBindUserForSavesAndAttendanceAndMapExistingEventSummary() throws Exception {
        var row = mock(ResultSet.class);
        var start = java.time.LocalDateTime.of(2026, 12, 10, 10, 0);
        var end = start.plusHours(2);
        when(row.getInt("event_id")).thenReturn(31);
        when(row.getString("title")).thenReturn("Recommended gathering");
        when(row.getString("category_name")).thenReturn("Music");
        when(row.getString("area")).thenReturn("Dhanmondi");
        when(row.getString("venue_name")).thenReturn("Auditorium");
        when(row.getObject("start_time", java.time.LocalDateTime.class)).thenReturn(start);
        when(row.getObject("end_time", java.time.LocalDateTime.class)).thenReturn(end);
        when(row.getBigDecimal("base_price")).thenReturn(new java.math.BigDecimal("150.00"));
        when(row.getString("poster_url")).thenReturn("https://example.com/poster.jpg");
        when(row.getBoolean("is_verified")).thenReturn(true);
        when(row.getBigDecimal("latitude")).thenReturn(new java.math.BigDecimal("23.7465"));
        when(row.getBigDecimal("longitude")).thenReturn(new java.math.BigDecimal("90.3760"));
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<EventSummary>>any(),
                eq(7), eq("PUBLISHED"), eq(7)))
                .thenAnswer(call -> {
                    String sql = normalize(call.getArgument(0));
                    assertTrue(sql.startsWith("with saved_events as ( select distinct ce.event_id"));
                    assertTrue(sql.contains("from collection_event ce join collection c on c.collection_id = ce.collection_id"));
                    assertTrue(sql.contains("where c.user_id = ?"));
                    assertTrue(sql.contains("select saved.category_id, count(*) as save_count"));
                    assertTrue(sql.contains("from saved_events s join event saved on saved.event_id = s.event_id"));
                    assertTrue(sql.contains("group by saved.category_id"));
                    assertTrue(sql.contains("join category_affinity affinity on affinity.category_id = e.category_id"));
                    assertTrue(sql.contains("where e.status = ?"));
                    assertTrue(sql.contains("e.end_time >= (now() at time zone 'asia/dhaka')"));
                    assertTrue(sql.contains("not exists (select 1 from saved_events s where s.event_id = e.event_id)"));
                    assertTrue(sql.contains("not exists (select 1 from attendance a where a.user_id = ? and a.event_id = e.event_id)"));
                    assertTrue(sql.endsWith("order by affinity.save_count desc, e.start_time, e.event_id limit 12"));
                    for (String column : List.of("e.base_price", "e.poster_url", "e.is_verified", "e.latitude", "e.longitude")) {
                        assertTrue(sql.contains(column), column);
                    }
                    return List.of(call.<RowMapper<EventSummary>>getArgument(1).mapRow(row, 0));
                });

        assertEquals(List.of(new EventSummary(31, "Recommended gathering", "Music", "Dhanmondi", "Auditorium",
                start, end, new java.math.BigDecimal("150.00"), "https://example.com/poster.jpg", true,
                23.7465, 90.3760, null)), repository.recommendationsForUser(7));
        verify(jdbc).query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<EventSummary>>any(),
                eq(7), eq("PUBLISHED"), eq(7));
        verifyNoMoreInteractions(jdbc);
    }

    @Test
    void noAttendanceRowsReturnEmptyHeatmapWithoutFallbackQuery() {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<HeatmapPoint>>any(), eq(7)))
                .thenReturn(List.of());
        assertEquals(List.of(), repository.heatmapForUser(7));
        verify(jdbc).query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<HeatmapPoint>>any(), eq(7));
        verifyNoMoreInteractions(jdbc);
    }

    @Test
    void noSavedCategoriesReturnEmptyRecommendationsWithoutPopularFallback() {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<EventSummary>>any(),
                eq(7), eq("PUBLISHED"), eq(7))).thenReturn(List.of());
        assertEquals(List.of(), repository.recommendationsForUser(7));
        verify(jdbc).query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<EventSummary>>any(),
                eq(7), eq("PUBLISHED"), eq(7));
        verifyNoMoreInteractions(jdbc);
    }

    @Test
    void recommendationsPreserveNullableSummaryFieldsFromExistingSchema() throws Exception {
        var row = mock(ResultSet.class);
        when(row.getInt("event_id")).thenReturn(31);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<EventSummary>>any(),
                eq(7), eq("PUBLISHED"), eq(7)))
                .thenAnswer(call -> List.of(call.<RowMapper<EventSummary>>getArgument(1).mapRow(row, 0)));
        var summary = repository.recommendationsForUser(7).getFirst();
        assertEquals(31, summary.id());
        assertNull(summary.price());
        assertNull(summary.posterUrl());
        assertNull(summary.latitude());
        assertNull(summary.longitude());
        assertNull(summary.distanceKm());
        assertFalse(summary.verified());
    }

    @Test
    void databaseFailuresPropagateToControllerRatherThanPretendingThereIsNoData() {
        var failure = new org.springframework.dao.DataAccessResourceFailureException("database unavailable");
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<HeatmapPoint>>any(), eq(7)))
                .thenThrow(failure);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<EventSummary>>any(),
                eq(7), eq("PUBLISHED"), eq(7))).thenThrow(failure);
        assertSame(failure, assertThrows(org.springframework.dao.DataAccessResourceFailureException.class,
                () -> repository.heatmapForUser(7)));
        assertSame(failure, assertThrows(org.springframework.dao.DataAccessResourceFailureException.class,
                () -> repository.recommendationsForUser(7)));
        when(jdbc.queryForObject(anyString(), eq(Long.class), eq(7))).thenThrow(failure);
        assertSame(failure, assertThrows(org.springframework.dao.DataAccessResourceFailureException.class,
                () -> repository.analyticsForUser(7)));
    }

    @Test
    void analyticsBindsOnlyCurrentUserAndMapsTotalsTopCategoriesAreasAndMonthlyTrends() {
        when(jdbc.queryForObject(contains("FROM attendance"), eq(Long.class), eq(7))).thenReturn(5L);
        when(jdbc.query(contains("ec.category_name"), org.mockito.ArgumentMatchers.<RowMapper<AttendanceAnalytics.NamedCount>>any(), eq(7)))
                .thenReturn(List.of(new AttendanceAnalytics.NamedCount("Music", 3L)));
        when(jdbc.query(contains("e.area"), org.mockito.ArgumentMatchers.<RowMapper<AttendanceAnalytics.NamedCount>>any(), eq(7)))
                .thenReturn(List.of(new AttendanceAnalytics.NamedCount("Gulshan", 4L)));
        when(jdbc.query(contains("attend_month"), org.mockito.ArgumentMatchers.<RowMapper<AttendanceAnalytics.MonthlyCount>>any(), eq(7)))
                .thenReturn(List.of(new AttendanceAnalytics.MonthlyCount("2026-11", 2L), new AttendanceAnalytics.MonthlyCount("2026-12", 3L)));

        AttendanceAnalytics analytics = repository.analyticsForUser(7);
        assertEquals(5L, analytics.totalAttended());
        assertEquals(List.of(new AttendanceAnalytics.NamedCount("Music", 3L)), analytics.topCategories());
        assertEquals(List.of(new AttendanceAnalytics.NamedCount("Gulshan", 4L)), analytics.topAreas());
        assertEquals(List.of(
                new AttendanceAnalytics.MonthlyCount("2026-11", 2L),
                new AttendanceAnalytics.MonthlyCount("2026-12", 3L)), analytics.monthlyTrends());
        verify(jdbc).queryForObject(contains("WHERE user_id = ?"), eq(Long.class), eq(7));
    }

    private static String normalize(String sql) {
        return sql.replaceAll("\\s+", " ").trim().toLowerCase(java.util.Locale.ROOT);
    }
}
