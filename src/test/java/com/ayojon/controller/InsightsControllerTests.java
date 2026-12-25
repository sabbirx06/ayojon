package com.ayojon.controller;

import com.ayojon.config.SecurityConfig;
import com.ayojon.model.AttendanceAnalytics;
import com.ayojon.model.HeatmapPoint;
import com.ayojon.model.InsightsRepository;
import com.ayojon.model.User;
import com.ayojon.model.UserRepository;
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
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(InsightsController.class)
@Import({SecurityConfig.class, InsightsControllerTests.TestSecurity.class})
class InsightsControllerTests {
    @TestConfiguration
    @EnableWebSecurity
    static class TestSecurity {}

    @Autowired MockMvc mvc;
    @MockitoBean InsightsRepository insights;
    @MockitoBean UserRepository users;

    @Test
    void heatmapUsesSessionEmailNotCallerSuppliedUserIdAndReturnsExactPersonalContract() throws Exception {
        when(insights.heatmapForUser(7)).thenReturn(List.of(
                new HeatmapPoint(12, "Gathering", "Dhanmondi", 23.7465, 90.3760, 1)));
        mvc.perform(get("/api/insights/heatmap?userId=99").session(authenticatedSession()))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        [{"eventId":12,"title":"Gathering","area":"Dhanmondi",
                          "latitude":23.7465,"longitude":90.3760,"checkInCount":1}]
                        """))
                .andExpect(jsonPath("$[0].length()").value(6));
        verify(users).findByEmail("user@example.com");
        verify(insights).heatmapForUser(7);
        verifyNoMoreInteractions(insights);
    }

    @Test
    void recommendationsUseSessionIdentityAndSerializeExistingEventSummary() throws Exception {
        var start = java.time.LocalDateTime.of(2026, 12, 10, 10, 0);
        when(insights.recommendationsForUser(7)).thenReturn(List.of(new com.ayojon.model.EventSummary(
                31, "Recommended gathering", "Music", "Dhanmondi", "Auditorium", start, start.plusHours(2),
                new java.math.BigDecimal("150.00"), "https://example.com/poster.jpg", true,
                23.7465, 90.3760, null)));
        mvc.perform(get("/api/insights/recommendations?userId=99").session(authenticatedSession()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(31))
                .andExpect(jsonPath("$[0].title").value("Recommended gathering"))
                .andExpect(jsonPath("$[0].category").value("Music"))
                .andExpect(jsonPath("$[0].startTime").value("2026-12-10T10:00:00"))
                .andExpect(jsonPath("$[0].price").value(150.00))
                .andExpect(jsonPath("$[0].posterUrl").value("https://example.com/poster.jpg"))
                .andExpect(jsonPath("$[0].verified").value(true));
        verify(insights).recommendationsForUser(7);
        verifyNoMoreInteractions(insights);
    }

    @Test
    void staleAccountCannotReadEitherInsight() throws Exception {
        var session = authenticatedSession();
        when(users.findByEmail("user@example.com")).thenReturn(Optional.empty());
        for (String route : List.of("heatmap", "recommendations", "analytics")) {
            mvc.perform(get("/api/insights/" + route).session(session))
                    .andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(insights);
    }

    @Test
    void anonymousRequestsAreUnauthorizedWithoutRepositoryAccess() throws Exception {
        for (String route : List.of("heatmap", "recommendations", "analytics")) {
            mvc.perform(get("/api/insights/" + route)).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(users, insights);
    }

    @Test
    void missingPrincipalIsUnauthorizedEvenWithoutSecurityFilter() {
        var controller = new InsightsController(insights, users);
        for (var action : List.<org.junit.jupiter.api.function.Executable>of(
                () -> controller.heatmap(null),
                () -> controller.recommendations(null),
                () -> controller.analytics(null))) {
            var error = org.junit.jupiter.api.Assertions.assertThrows(
                    org.springframework.web.server.ResponseStatusException.class, action);
            org.junit.jupiter.api.Assertions.assertEquals(401, error.getStatusCode().value());
        }
        verifyNoInteractions(users, insights);
    }

    @Test
    void insightDatabaseFailuresReturnGeneric503WithoutSqlDetails() throws Exception {
        when(insights.heatmapForUser(7)).thenThrow(new org.springframework.jdbc.BadSqlGrammarException(
                "query", "SELECT secret FROM attendance", new java.sql.SQLException("private host details")));
        when(insights.recommendationsForUser(7)).thenThrow(new org.springframework.dao.DataAccessResourceFailureException(
                "SELECT secret FROM collection at private host"));
        for (String route : List.of("heatmap", "recommendations")) {
            mvc.perform(get("/api/insights/" + route).session(authenticatedSession()))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(content().json("{\"message\":\"Insights are temporarily unavailable.\"}"));
        }
    }

    @Test
    void accountLookupFailureReturnsGeneric503BeforeInsightQuery() throws Exception {
        var session = authenticatedSession();
        when(users.findByEmail("user@example.com")).thenThrow(
                new org.springframework.dao.DataAccessResourceFailureException("private database host"));
        for (String route : List.of("heatmap", "recommendations")) {
            mvc.perform(get("/api/insights/" + route).session(session))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(content().json("{\"message\":\"Insights are temporarily unavailable.\"}"));
        }
        verifyNoInteractions(insights);
    }

    @Test
    void usersWithoutHistoryOrSavesReceiveEmptyArrays() throws Exception {
        when(insights.heatmapForUser(7)).thenReturn(List.of());
        when(insights.recommendationsForUser(7)).thenReturn(List.of());
        for (String route : List.of("heatmap", "recommendations")) {
            mvc.perform(get("/api/insights/" + route).session(authenticatedSession()))
                    .andExpect(status().isOk()).andExpect(content().json("[]"));
        }
        when(insights.analyticsForUser(7)).thenReturn(new AttendanceAnalytics(0L, List.of(), List.of(), List.of()));
        mvc.perform(get("/api/insights/analytics").session(authenticatedSession()))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"totalAttended\":0,\"topCategories\":[],\"topAreas\":[],\"monthlyTrends\":[]}"));
    }

    @Test
    void analyticsUsesSessionIdentityAndSerializesPersonalBreakdown() throws Exception {
        when(insights.analyticsForUser(7)).thenReturn(new AttendanceAnalytics(
                4L,
                List.of(new AttendanceAnalytics.NamedCount("Music", 3L)),
                List.of(new AttendanceAnalytics.NamedCount("Gulshan", 2L)),
                List.of(new AttendanceAnalytics.MonthlyCount("2026-11", 4L))));
        mvc.perform(get("/api/insights/analytics?userId=99").session(authenticatedSession()))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"totalAttended":4,
                         "topCategories":[{"name":"Music","count":3}],
                         "topAreas":[{"name":"Gulshan","count":2}],
                         "monthlyTrends":[{"month":"2026-11","count":4}]}
                        """));
        verify(insights).analyticsForUser(7);
        verifyNoMoreInteractions(insights);
    }

    @Test
    void analyticsDatabaseFailureReturnsGeneric503() throws Exception {
        when(insights.analyticsForUser(7)).thenThrow(
                new org.springframework.dao.DataAccessResourceFailureException("secret postgres host"));
        mvc.perform(get("/api/insights/analytics").session(authenticatedSession()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().json("{\"message\":\"Insights are temporarily unavailable.\"}"));
    }

    private MockHttpSession authenticatedSession() {
        when(users.findByEmail("user@example.com"))
                .thenReturn(Optional.of(new User(7, "Test User", "user@example.com", "USER", 0, "hash")));
        var session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(
                UsernamePasswordAuthenticationToken.authenticated("user@example.com", "", List.of())));
        return session;
    }
}
