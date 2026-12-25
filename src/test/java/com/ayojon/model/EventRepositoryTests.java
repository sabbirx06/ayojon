package com.ayojon.model;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EventRepositoryTests {
    @Test
    void searchWithoutFiltersOnlyShowsUpcomingPublishedEvents() {
        var query = EventRepository.searchQuery(new EventFilter(null, null, null, null, null, null));
        assertEquals(EventRepository.SEARCH + "\nORDER BY e.start_time, e.event_id\nLIMIT 100", query.sql());
        assertEquals(List.of("PUBLISHED"), query.args());
    }

    @Test
    void everyFilterAddsOneConditionWithBoundValues() {
        var query = EventRepository.searchQuery(new EventFilter("jazz", 3, "Dhaka",
                LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 22), "paid"));
        assertTrue(query.sql().contains("AND (e.title ILIKE ? OR e.description ILIKE ? OR c.category_name ILIKE ? OR e.venue_name ILIKE ? OR e.area ILIKE ?)"));
        assertTrue(query.sql().contains("AND e.category_id = ?"));
        assertTrue(query.sql().contains("AND (e.area ILIKE ? OR e.venue_address ILIKE ?)"));
        assertTrue(query.sql().contains("AND e.end_time >= ?"));
        assertTrue(query.sql().contains("AND e.start_time < ?"));
        assertTrue(query.sql().contains("AND e.base_price > 0"));
        assertFalse(query.sql().contains("jazz"), "values must never be pasted into the SQL");
        assertEquals(List.of("PUBLISHED", "%jazz%", "%jazz%", "%jazz%", "%jazz%", "%jazz%", 3, "Dhaka", "%Dhaka%",
                LocalDateTime.of(2026, 11, 20, 0, 0), LocalDateTime.of(2026, 11, 23, 0, 0)), query.args());
    }

    @Test
    void freeFilterTreatsMissingPriceAsFree() {
        var query = EventRepository.searchQuery(new EventFilter(null, null, null, null, null, "free"));
        assertTrue(query.sql().contains("AND COALESCE(e.base_price, 0) = 0"));
        assertFalse(query.sql().contains("e.base_price > 0"));
    }

    @Test
    void wildcardsTypedByUserAreMatchedLiterally() {
        var query = EventRepository.searchQuery(new EventFilter("100%_off", null, null, null, null, null));
        assertEquals("%100\\%\\_off%", query.args().get(1));
    }

    @Test
    void detailsMapEveryColumn() throws Exception {
        var row = mock(ResultSet.class);
        var start = LocalDateTime.of(2026, 11, 20, 15, 0);
        var end = LocalDateTime.of(2026, 11, 21, 23, 0);
        when(row.getInt("event_id")).thenReturn(3);
        when(row.getString("title")).thenReturn("Gulshan Street Food Carnival");
        when(row.getString("description")).thenReturn("Over 40 street food stalls.");
        when(row.getString("category_name")).thenReturn("Food & Festivals");
        when(row.getString("area")).thenReturn("Gulshan");
        when(row.getString("venue_name")).thenReturn("Gulshan Youth Club Grounds");
        when(row.getString("venue_address")).thenReturn("Road 113, Gulshan-2, Dhaka 1212");
        when(row.getObject("start_time", LocalDateTime.class)).thenReturn(start);
        when(row.getObject("end_time", LocalDateTime.class)).thenReturn(end);
        when(row.getBigDecimal("base_price")).thenReturn(new BigDecimal("200.00"));
        when(row.getString("poster_url")).thenReturn("https://example.com/poster.jpg");
        when(row.getString("ticket_url")).thenReturn("https://example.com/tickets");
        when(row.getBoolean("is_verified")).thenReturn(true);
        when(row.getString("organizer_name")).thenReturn("Dhaka Events Lab");

        assertEquals(new EventDetails(3, "Gulshan Street Food Carnival", "Over 40 street food stalls.",
                "Food & Festivals", "Gulshan", "Gulshan Youth Club Grounds", "Road 113, Gulshan-2, Dhaka 1212",
                start, end, new BigDecimal("200.00"), "https://example.com/poster.jpg",
                "https://example.com/tickets", true, "Dhaka Events Lab"), EventRepository.toDetails(row));
    }

    @Test
    void publicDetailsOnlyFindPublishedEvents() {
        var jdbc = mock(JdbcTemplate.class);
        assertTrue(new EventRepository(jdbc).findPublicById(5).isEmpty());
        verify(jdbc).query(eq(EventRepository.PUBLIC_DETAILS),
                org.mockito.ArgumentMatchers.<RowMapper<EventDetails>>any(), eq(5), eq("PUBLISHED"));
        assertTrue(EventRepository.PUBLIC_DETAILS.contains("e.event_id = ? AND e.status = ?"));
    }

    @Test
    void publicQueriesUseOnlyThePublishedStatus() {
        // DRAFT and rejected submissions (stored as CANCELLED) must never be public.
        assertEquals("PUBLISHED", EventRepository.PUBLIC_STATUS);
        for (String sql : List.of(EventRepository.SEARCH, EventRepository.PUBLIC_DETAILS)) {
            assertTrue(sql.contains("e.status = ?"));
            assertFalse(sql.contains("<>"), "visibility must be an allow-list, not 'everything except drafts'");
        }
    }

    @Test
    void postersComeFromTheColumnOrganizersWrite() {
        assertTrue(EventRepository.SEARCH.contains("e.poster_url"));
        assertTrue(EventRepository.PUBLIC_DETAILS.contains("e.poster_url"));
    }

    @Test
    void nearbyAddsDistanceConditionAndSortsClosestFirst() {
        var query = EventRepository.searchQuery(new EventFilter(null, null, null, null, null, null, 23.81, 90.41, 5));
        assertTrue(query.sql().contains("e.latitude IS NOT NULL"));
        assertTrue(query.sql().contains("<= ?"));
        assertTrue(query.sql().contains("ORDER BY " + EventRepository.DISTANCE_KM));
        assertEquals(List.of("PUBLISHED", 23.81, 23.81, 90.41, 5, 23.81, 23.81, 90.41), query.args());
    }

    @Test
    void haversineGivesRoughlyTheRightDistance() {
        // Banani to Dhanmondi is about 6 km
        double km = EventRepository.haversineKm(23.7937, 90.4066, 23.7461, 90.3742);
        assertTrue(km > 5 && km < 7);
    }

    @Test
    void eventMapperConvertsNumericCoordinatesFromBigDecimalSafely() throws Exception {
        var row = mock(ResultSet.class);
        when(row.getInt("event_id")).thenReturn(1);
        when(row.getInt("organizer_id")).thenReturn(10);
        when(row.getString("organizer_name")).thenReturn("Org");
        when(row.getString("category_name")).thenReturn("Music");
        when(row.getString("venue_name")).thenReturn("Hall");
        when(row.getString("area_name")).thenReturn("Banani");
        when(row.getString("title")).thenReturn("Concert");
        when(row.getString("description")).thenReturn("Desc");
        when(row.getString("start_time")).thenReturn("2026-11-20 18:00:00");
        when(row.getString("end_time")).thenReturn("2026-11-20 22:00:00");
        when(row.getString("status")).thenReturn("PUBLISHED");
        when(row.getString("created_at")).thenReturn("2026-11-12 10:00:00");
        when(row.getString("venue_address")).thenReturn("Road 11");
        when(row.getBigDecimal("latitude")).thenReturn(new BigDecimal("23.7937000"));
        when(row.getBigDecimal("longitude")).thenReturn(null);
        when(row.getBoolean("is_verified")).thenReturn(true);

        Event mapped = EventRepository.toEvent(row);
        assertEquals(23.7937, mapped.latitude());
        assertNull(mapped.longitude());
        assertTrue(mapped.verified());
        verify(row, never()).getObject(anyString(), eq(Double.class));
    }
}
