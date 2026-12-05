package com.ayojon.controller;

import com.ayojon.config.SecurityConfig;
import com.ayojon.model.EventChangeNotifier;
import com.ayojon.model.EventDetails;
import com.ayojon.model.EventFollowRepository;
import com.ayojon.model.EventRepository;
import com.ayojon.model.FollowedEvent;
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

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({EventFollowController.class, EventController.class, AuthController.class})
@Import({SecurityConfig.class, EventFollowControllerTests.TestSecurity.class})
class EventFollowControllerTests {
    @TestConfiguration
    @EnableWebSecurity
    static class TestSecurity {}

    @Autowired MockMvc mvc;
    @MockitoBean EventFollowRepository follows;
    @MockitoBean EventRepository events;
    @MockitoBean UserRepository users;
    @MockitoBean EventChangeNotifier notifier;

    @Test
    void unauthenticatedUserCannotReadOrModifyFollows() throws Exception {
        mvc.perform(get("/api/events/following")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/events/3/follow")).andExpect(status().isUnauthorized());
        var csrf = csrf(new MockHttpSession());
        mvc.perform(post("/api/events/3/follow").session(csrf.session()).header(csrf.header(), csrf.token()))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(follows, events);
    }

    @Test
    void normalUserCanFollowAndUnfollowPublishedEvent() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.of(new EventDetails(
                3, "Jazz Night", "Live music", "Music", "Banani", "Rooftop",
                "Road 11", LocalDateTime.of(2026, 11, 20, 18, 0), LocalDateTime.of(2026, 11, 20, 22, 0),
                BigDecimal.ZERO, null, null, true, "Org")));
        when(follows.countFollowers(3)).thenReturn(1).thenReturn(0);

        var csrf = csrf(session);
        mvc.perform(post("/api/events/3/follow").session(session).header(csrf.header(), csrf.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.following").value(true))
                .andExpect(jsonPath("$.followerCount").value(1));
        verify(follows).follow(7, 3);

        var csrf2 = csrf(session);
        mvc.perform(delete("/api/events/3/follow").session(session).header(csrf2.header(), csrf2.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.following").value(false))
                .andExpect(jsonPath("$.followerCount").value(0));
        verify(follows).unfollow(7, 3);
    }

    @Test
    void followingDraftOrMissingEventReturnsNotFound() throws Exception {
        var session = userSession();
        when(events.findPublicById(99)).thenReturn(Optional.empty());
        var csrf = csrf(session);

        mvc.perform(post("/api/events/99/follow").session(session).header(csrf.header(), csrf.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("This event could not be found."));
        verify(follows, never()).follow(anyInt(), anyInt());
    }

    @Test
    void followStatusAndListReflectCurrentUser() throws Exception {
        var session = userSession();
        when(follows.isFollowing(7, 3)).thenReturn(true);
        when(follows.countFollowers(3)).thenReturn(5);
        when(follows.findFollowedByUserId(7)).thenReturn(List.of(new FollowedEvent(
                3, "Jazz Night", "Music", "Banani", "Rooftop",
                LocalDateTime.of(2026, 11, 20, 18, 0), LocalDateTime.of(2026, 11, 20, 22, 0),
                "PUBLISHED", true, LocalDateTime.of(2026, 11, 15, 12, 0))));

        mvc.perform(get("/api/events/3/follow").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.following").value(true))
                .andExpect(jsonPath("$.followerCount").value(5));

        mvc.perform(get("/api/events/following").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].eventId").value(3))
                .andExpect(jsonPath("$[0].status").value("PUBLISHED"));
    }

    @Test
    void databaseErrorReturnsReadableMessageInsteadOfOpaqueFailure() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.of(new EventDetails(
                3, "Jazz Night", "Live music", "Music", "Banani", "Rooftop",
                "Road 11", LocalDateTime.of(2026, 11, 20, 18, 0), LocalDateTime.of(2026, 11, 20, 22, 0),
                BigDecimal.ZERO, null, null, true, "Org")));
        doThrow(new DataAccessResourceFailureException("relation event_follow does not exist"))
                .when(follows).follow(7, 3);

        var csrf = csrf(session);
        mvc.perform(post("/api/events/3/follow").session(session).header(csrf.header(), csrf.token()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Follow service unavailable. Ensure the event_follow table exists in PostgreSQL."));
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
