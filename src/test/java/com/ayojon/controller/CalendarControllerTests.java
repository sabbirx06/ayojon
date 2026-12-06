package com.ayojon.controller;

import com.ayojon.config.SecurityConfig;
import com.ayojon.model.CalendarEvent;
import com.ayojon.model.CalendarRepository;
import com.ayojon.model.CollectionRepository;
import com.ayojon.model.EventCollection;
import com.ayojon.model.User;
import com.ayojon.model.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** F2 (Nora): GET /api/calendar/export. */
@WebMvcTest({CalendarController.class, AuthController.class})
@Import({SecurityConfig.class, CalendarControllerTests.TestSecurity.class})
class CalendarControllerTests {
    @TestConfiguration
    @EnableWebSecurity
    static class TestSecurity {}

    @Autowired MockMvc mvc;
    @MockitoBean CalendarRepository calendar;
    @MockitoBean CollectionRepository collections;
    @MockitoBean UserRepository users;

    @Test
    void exportNeedsALogin() throws Exception {
        mvc.perform(get("/api/calendar/export")).andExpect(status().isUnauthorized());
        verifyNoInteractions(calendar, collections);
    }

    @Test
    void savedEventsDownloadAsIcsByDefault() throws Exception {
        when(calendar.findUpcomingSaved(7, null)).thenReturn(List.of(event(12)));

        mvc.perform(get("/api/calendar/export").session(userSession()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/calendar;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("ayojon-saved-events.ics")))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("BEGIN:VCALENDAR")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("UID:event-12@ayojon")));
    }

    @Test
    void savedEventsDownloadAsCsv() throws Exception {
        when(calendar.findUpcomingSaved(7, null)).thenReturn(List.of(event(12)));

        mvc.perform(get("/api/calendar/export").param("format", "csv").session(userSession()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("ayojon-saved-events.csv")))
                .andExpect(content().string(org.hamcrest.Matchers.startsWith("Subject,Start Date,")));
    }

    @Test
    void oneEventCanBeExportedByIdWithoutSavingIt() throws Exception {
        when(calendar.findPublished(12)).thenReturn(Optional.of(event(12)));

        mvc.perform(get("/api/calendar/export").param("eventId", "12").session(userSession()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("ayojon-event-12.ics")));
        verify(calendar, never()).findUpcomingSaved(anyInt(), any());
    }

    @Test
    void anUnpublishedOrMissingEventAnswers404() throws Exception {
        when(calendar.findPublished(99)).thenReturn(Optional.empty());

        mvc.perform(get("/api/calendar/export").param("eventId", "99").session(userSession()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("This event could not be found."));
    }

    @Test
    void aCollectionMustBeTheUsersOwn() throws Exception {
        when(collections.findOwned(7, 5)).thenReturn(Optional.empty());

        mvc.perform(get("/api/calendar/export").param("collectionId", "5").session(userSession()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("This collection could not be found."));
        verify(calendar, never()).findUpcomingSaved(anyInt(), any());
    }

    @Test
    void anOwnedCollectionExportsOnlyItsEvents() throws Exception {
        when(collections.findOwned(7, 5)).thenReturn(Optional.of(new EventCollection(5, "Weekend food", false, false, 1)));
        when(calendar.findUpcomingSaved(7, 5)).thenReturn(List.of(event(12)));

        mvc.perform(get("/api/calendar/export").param("collectionId", "5").session(userSession()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("ayojon-collection-5.ics")));
    }

    @Test
    void nothingToExportIsAFriendly404() throws Exception {
        when(calendar.findUpcomingSaved(7, null)).thenReturn(List.of());

        mvc.perform(get("/api/calendar/export").session(userSession()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(CalendarController.NOTHING_TO_EXPORT));
    }

    @Test
    void badRequestsAreRejected() throws Exception {
        var session = userSession();
        mvc.perform(get("/api/calendar/export").param("format", "pdf").session(session)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/calendar/export").param("eventId", "1").param("collectionId", "2").session(session))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/calendar/export").param("eventId", "0").session(session)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/calendar/export").param("eventId", "abc").session(session)).andExpect(status().isBadRequest());
        verifyNoInteractions(calendar);
    }

    private static CalendarEvent event(int id) {
        return new CalendarEvent(id, "Jazz Night", "Live music", "Music", "Army Stadium", "Dhaka Cantonment",
                LocalDateTime.of(2026, 11, 20, 15, 0), LocalDateTime.of(2026, 11, 20, 18, 30),
                new BigDecimal("500.00"), "https://tickets.example.com/jazz", 23.8103, 90.4125, 0);
    }

    private MockHttpSession userSession() {
        when(users.findByEmail("user@example.com"))
                .thenReturn(Optional.of(new User(7, "Normal User", "user@example.com", "USER", 0, "hash")));
        var session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(
                UsernamePasswordAuthenticationToken.authenticated(
                        "user@example.com", "", List.of(new SimpleGrantedAuthority("ROLE_USER")))));
        return session;
    }
}
