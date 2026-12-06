package com.ayojon.controller;

import com.ayojon.config.SecurityConfig;
import com.ayojon.model.DisputeReport;
import com.ayojon.model.DisputeRepository;
import com.ayojon.model.EventDetails;
import com.ayojon.model.EventRepository;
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
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** F3 (Nora): POST /api/disputes and GET /api/disputes/mine. */
@WebMvcTest({DisputeController.class, AuthController.class})
@Import({SecurityConfig.class, DisputeControllerTests.TestSecurity.class})
class DisputeControllerTests {
    @TestConfiguration
    @EnableWebSecurity
    static class TestSecurity {}

    static final String VALID = "{\"eventId\":3,\"reason\":\"INACCURATE_VENUE\",\"details\":\"The venue is in Gulshan, not Banani.\"}";

    @Autowired MockMvc mvc;
    @MockitoBean DisputeRepository disputes;
    @MockitoBean EventRepository events;
    @MockitoBean UserRepository users;

    @Test
    void guestsCannotReportOrReadReports() throws Exception {
        mvc.perform(get("/api/disputes/mine")).andExpect(status().isUnauthorized());
        var csrf = csrf(new MockHttpSession());
        mvc.perform(post("/api/disputes").session(csrf.session()).header(csrf.header(), csrf.token())
                .contentType("application/json").content(VALID)).andExpect(status().isUnauthorized());
        verifyNoInteractions(disputes);
    }

    @Test
    void postWithoutTheCsrfTokenIsRejected() throws Exception {
        mvc.perform(post("/api/disputes").session(userSession()).contentType("application/json").content(VALID))
                .andExpect(status().isForbidden());
        verifyNoInteractions(disputes);
    }

    @Test
    void aUserCanReportAPublishedEventWithAStructuredReason() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.of(publishedEvent()));
        when(events.findOrganizerId(3)).thenReturn(Optional.of(10));
        when(disputes.hasOpenReport(7, 3)).thenReturn(false);
        when(disputes.countSince(7, 24)).thenReturn(0);
        when(disputes.create(eq(7), eq(3), eq("Inaccurate venue details"), eq("The venue is in Gulshan, not Banani.")))
                .thenReturn(41);

        var csrf = csrf(session);
        mvc.perform(post("/api/disputes").session(session).header(csrf.header(), csrf.token())
                .contentType("application/json").content(VALID))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reportId").value(41))
                .andExpect(jsonPath("$.status").value("PENDING"));
        verify(disputes).create(7, 3, "Inaccurate venue details", "The venue is in Gulshan, not Banani.");
    }

    @Test
    void theReporterIsTheSignedInUserNotSomethingTheBodyClaims() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.of(publishedEvent()));
        when(events.findOrganizerId(3)).thenReturn(Optional.of(10));
        when(disputes.create(anyInt(), anyInt(), anyString(), anyString())).thenReturn(1);

        var csrf = csrf(session);
        mvc.perform(post("/api/disputes").session(session).header(csrf.header(), csrf.token())
                .contentType("application/json")
                .content("{\"eventId\":3,\"reason\":\"SPAM\",\"reporterId\":999,\"details\":\"Posted five times today.\"}"))
                .andExpect(status().isCreated());
        verify(disputes).create(eq(7), eq(3), eq("Spam or duplicate listing"), anyString());
    }

    @Test
    void aCancelledButOnceLiveEventCanStillBeReported() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.empty());
        when(events.findCancelledById(3)).thenReturn(Optional.of(publishedEvent()));
        when(events.findOrganizerId(3)).thenReturn(Optional.of(10));
        when(disputes.create(anyInt(), anyInt(), anyString(), anyString())).thenReturn(2);

        var csrf = csrf(session);
        mvc.perform(post("/api/disputes").session(session).header(csrf.header(), csrf.token())
                .contentType("application/json").content(VALID)).andExpect(status().isCreated());
    }

    @Test
    void invalidReportsAreRejectedBeforeAnythingIsSaved() throws Exception {
        var session = userSession();
        var csrf = csrf(session);
        String[] bodies = {
                "{\"reason\":\"SPAM\",\"details\":\"Posted five times today.\"}",                         // no event
                "{\"eventId\":0,\"reason\":\"SPAM\",\"details\":\"Posted five times today.\"}",            // bad id
                "{\"eventId\":3,\"details\":\"Posted five times today.\"}",                               // no reason
                "{\"eventId\":3,\"reason\":\"BORING\",\"details\":\"Posted five times today.\"}",          // unknown reason
                "{\"eventId\":3,\"reason\":\"SPAM\",\"details\":\"short\"}",                              // too short
                "{\"eventId\":3,\"reason\":\"SPAM\",\"details\":\"         short          \"}",            // short once trimmed
                "{\"eventId\":3,\"reason\":\"SPAM\",\"details\":\"" + "x".repeat(1001) + "\"}",           // too long
                "not json"
        };
        for (String body : bodies) {
            mvc.perform(post("/api/disputes").session(session).header(csrf.header(), csrf.token())
                    .contentType("application/json").content(body))
                    .andExpect(status().isBadRequest());
        }
        verify(disputes, never()).create(anyInt(), anyInt(), anyString(), anyString());
    }

    @Test
    void aDraftOrMissingEventAnswers404() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.empty());
        when(events.findCancelledById(3)).thenReturn(Optional.empty());

        var csrf = csrf(session);
        mvc.perform(post("/api/disputes").session(session).header(csrf.header(), csrf.token())
                .contentType("application/json").content(VALID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("This event could not be found."));
        verify(disputes, never()).create(anyInt(), anyInt(), anyString(), anyString());
    }

    @Test
    void anOrganizerCannotReportTheirOwnListing() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.of(publishedEvent()));
        when(events.findOrganizerId(3)).thenReturn(Optional.of(7));

        var csrf = csrf(session);
        mvc.perform(post("/api/disputes").session(session).header(csrf.header(), csrf.token())
                .contentType("application/json").content(VALID))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("You can't report your own listing."));
        verify(disputes, never()).create(anyInt(), anyInt(), anyString(), anyString());
    }

    @Test
    void aSecondOpenReportOnTheSameEventIsAConflict() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.of(publishedEvent()));
        when(events.findOrganizerId(3)).thenReturn(Optional.of(10));
        when(disputes.hasOpenReport(7, 3)).thenReturn(true);

        var csrf = csrf(session);
        mvc.perform(post("/api/disputes").session(session).header(csrf.header(), csrf.token())
                .contentType("application/json").content(VALID))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(DisputeController.DUPLICATE));
        verify(disputes, never()).create(anyInt(), anyInt(), anyString(), anyString());
    }

    @Test
    void aDoubleClickRaceCaughtByTheUniqueIndexIsAlsoAConflict() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.of(publishedEvent()));
        when(events.findOrganizerId(3)).thenReturn(Optional.of(10));
        when(disputes.create(anyInt(), anyInt(), anyString(), anyString())).thenThrow(new DuplicateKeyException("uq"));

        var csrf = csrf(session);
        mvc.perform(post("/api/disputes").session(session).header(csrf.header(), csrf.token())
                .contentType("application/json").content(VALID))
                .andExpect(status().isConflict());
    }

    @Test
    void tooManyReportsInADayAreRefused() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.of(publishedEvent()));
        when(events.findOrganizerId(3)).thenReturn(Optional.of(10));
        when(disputes.countSince(7, 24)).thenReturn(DisputeController.MAX_REPORTS_PER_DAY);

        var csrf = csrf(session);
        mvc.perform(post("/api/disputes").session(session).header(csrf.header(), csrf.token())
                .contentType("application/json").content(VALID))
                .andExpect(status().isTooManyRequests());
        verify(disputes, never()).create(anyInt(), anyInt(), anyString(), anyString());
    }

    @Test
    void mineListsOnlyTheSignedInUsersReports() throws Exception {
        when(disputes.findByReporter(7)).thenReturn(List.of(new DisputeReport(41, 7, "Normal User", 3, "Jazz Night",
                "Spam or duplicate listing", "Posted five times today.", "PENDING", "2026-12-05 09:30:00")));

        mvc.perform(get("/api/disputes/mine").session(userSession()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].reportId").value(41))
                .andExpect(jsonPath("$[0].reason").value("Spam or duplicate listing"))
                .andExpect(jsonPath("$[0].status").value("PENDING"));
        verify(disputes).findByReporter(7);
        verify(disputes, never()).findAll();
    }

    private EventDetails publishedEvent() {
        return new EventDetails(3, "Jazz Night", "Live music", "Music", "Banani", "Rooftop",
                "Road 11", LocalDateTime.of(2026, 11, 20, 18, 0), LocalDateTime.of(2026, 11, 20, 22, 0),
                BigDecimal.ZERO, null, null, true, "Org");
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
