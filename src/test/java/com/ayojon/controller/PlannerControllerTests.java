package com.ayojon.controller;

import com.ayojon.config.SecurityConfig;
import com.ayojon.model.EventDetails;
import com.ayojon.model.EventRepository;
import com.ayojon.model.PlannedEvent;
import com.ayojon.model.PlannerRepository;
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
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({PlannerController.class, AuthController.class})
@Import({SecurityConfig.class, PlannerControllerTests.TestSecurity.class})
class PlannerControllerTests {
    @TestConfiguration
    @EnableWebSecurity
    static class TestSecurity {}

    @Autowired MockMvc mvc;
    @MockitoBean PlannerRepository planner;
    @MockitoBean EventRepository events;
    @MockitoBean UserRepository users;

    @Test
    void unauthenticatedUserCannotReadOrModifyPlanner() throws Exception {
        mvc.perform(get("/api/planner")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/planner/events/3")).andExpect(status().isUnauthorized());
        var csrf = csrf(new MockHttpSession());
        mvc.perform(post("/api/planner/events/3").session(csrf.session()).header(csrf.header(), csrf.token()))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(planner, events);
    }

    @Test
    void addingOverlappingEventsReportsCollisionDetailsAndRemovalClearsIt() throws Exception {
        var session = userSession();
        LocalDateTime start3 = LocalDateTime.of(2026, 11, 20, 15, 0);
        LocalDateTime end3 = LocalDateTime.of(2026, 11, 20, 18, 0);
        LocalDateTime start4 = LocalDateTime.of(2026, 11, 20, 17, 0);
        LocalDateTime end4 = LocalDateTime.of(2026, 11, 20, 20, 0);

        when(events.findPublicById(3)).thenReturn(Optional.of(new EventDetails(
                3, "Jazz Night", "Live music", "Music", "Banani", "Rooftop",
                "Road 11", start3, end3, BigDecimal.ZERO, null, null, true, "Org")));
        when(events.findPublicById(4)).thenReturn(Optional.of(new EventDetails(
                4, "Pottery Pop-up", "Clay art", "Arts", "Dhanmondi", "Studio",
                "Road 5", start4, end4, BigDecimal.valueOf(500), null, null, false, "Org")));

        PlannedEvent planned3 = new PlannedEvent(3, "Jazz Night", "Music", "Banani", "Rooftop", start3, end3, "PUBLISHED", true);
        PlannedEvent planned4 = new PlannedEvent(4, "Pottery Pop-up", "Arts", "Dhanmondi", "Studio", start4, end4, "PUBLISHED", false);

        when(planner.addEvent(7, 3, start3, end3)).thenReturn(true);
        when(planner.addEvent(7, 4, start4, end4)).thenReturn(true);
        when(planner.removeEvent(7, 3)).thenReturn(true);
        when(planner.findPlannedEventsByUserId(7))
                .thenReturn(List.of(planned3))
                .thenReturn(List.of(planned3, planned4))
                .thenReturn(List.of(planned4));

        var csrf1 = csrf(session);
        mvc.perform(post("/api/planner/events/3").session(session).header(csrf1.header(), csrf1.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inPlanner").value(true))
                .andExpect(jsonPath("$.added").value(true))
                .andExpect(jsonPath("$.hasOverlap").value(false))
                .andExpect(jsonPath("$.message").value("Added to your planner."));

        var csrf2 = csrf(session);
        mvc.perform(post("/api/planner/events/4").session(session).header(csrf2.header(), csrf2.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inPlanner").value(true))
                .andExpect(jsonPath("$.added").value(true))
                .andExpect(jsonPath("$.hasOverlap").value(true))
                .andExpect(jsonPath("$.message", containsString("Jazz Night")))
                .andExpect(jsonPath("$.eventOverlaps[0].firstEventId").value(3))
                .andExpect(jsonPath("$.eventOverlaps[0].secondEventId").value(4))
                .andExpect(jsonPath("$.planner.overlaps.length()").value(1));

        var csrf3 = csrf(session);
        mvc.perform(delete("/api/planner/events/3").session(session).header(csrf3.header(), csrf3.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inPlanner").value(false))
                .andExpect(jsonPath("$.hasOverlap").value(false))
                .andExpect(jsonPath("$.planner.events.length()").value(1))
                .andExpect(jsonPath("$.planner.overlaps.length()").value(0));
    }

    @Test
    void addingMissingOrUnpublishedEventReturnsNotFound() throws Exception {
        var session = userSession();
        when(events.findPublicById(99)).thenReturn(Optional.empty());
        var csrf = csrf(session);

        mvc.perform(post("/api/planner/events/99").session(session).header(csrf.header(), csrf.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("This event could not be found."));
        verify(planner, never()).addEvent(anyInt(), anyInt(), any(), any());
    }

    @Test
    void plannerSummaryAndStatusReflectCurrentUserSchedule() throws Exception {
        var session = userSession();
        LocalDateTime start3 = LocalDateTime.of(2026, 11, 20, 15, 0);
        LocalDateTime end3 = LocalDateTime.of(2026, 11, 20, 18, 0);
        LocalDateTime start4 = LocalDateTime.of(2026, 11, 20, 16, 30);
        LocalDateTime end4 = LocalDateTime.of(2026, 11, 20, 19, 0);

        when(planner.isInPlanner(7, 3)).thenReturn(true);
        when(planner.findPlannedEventsByUserId(7)).thenReturn(List.of(
                new PlannedEvent(3, "Jazz Night", "Music", "Banani", "Rooftop", start3, end3, "PUBLISHED", true),
                new PlannedEvent(4, "Pottery Pop-up", "Arts", "Dhanmondi", "Studio", start4, end4, "PUBLISHED", false)));

        mvc.perform(get("/api/planner/events/3").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inPlanner").value(true));

        mvc.perform(get("/api/planner").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events.length()").value(2))
                .andExpect(jsonPath("$.overlaps.length()").value(1))
                .andExpect(jsonPath("$.conflictingEventIds.length()").value(2));
    }

    @Test
    void databaseErrorReturnsReadableMessage() throws Exception {
        var session = userSession();
        doThrow(new DataAccessResourceFailureException("relation itinerary does not exist"))
                .when(planner).findPlannedEventsByUserId(7);

        mvc.perform(get("/api/planner").session(session))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Planner service unavailable. Ensure the itinerary and itinerary_item tables exist in PostgreSQL."));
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

    private Csrf csrf(MockHttpSession session) throws Exception {
        var response = mvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk()).andReturn();
        JsonNode body = JsonMapper.builder().build().readTree(response.getResponse().getContentAsString());
        return new Csrf(session, body.get("headerName").stringValue(), body.get("token").stringValue());
    }

    private record Csrf(MockHttpSession session, String header, String token) {}
}
