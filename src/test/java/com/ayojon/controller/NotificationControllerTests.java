package com.ayojon.controller;

import com.ayojon.config.SecurityConfig;
import com.ayojon.model.Notification;
import com.ayojon.model.NotificationCreatedEvent;
import com.ayojon.model.NotificationRepository;
import com.ayojon.model.User;
import com.ayojon.model.UserRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({NotificationController.class, AuthController.class})
@Import({SecurityConfig.class, NotificationControllerTests.TestSecurity.class})
class NotificationControllerTests {
    @TestConfiguration
    @EnableWebSecurity
    static class TestSecurity {}

    @Autowired MockMvc mvc;
    @Autowired ApplicationEventPublisher publisher;
    @MockitoBean NotificationRepository notifications;
    @MockitoBean UserRepository users;

    @Test
    void unauthenticatedRequestsAreRejected() throws Exception {
        mvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/notifications/stream")).andExpect(status().isUnauthorized());
        verifyNoInteractions(notifications);
    }

    @Test
    void userCanListAndMarkNotificationsAsRead() throws Exception {
        var session = userSession();
        var item = new Notification(11, 7, 3, "Jazz Night", "\"Jazz Night\" — Time updated.",
                false, LocalDateTime.of(2026, 11, 16, 10, 0));
        when(notifications.findByUserId(7)).thenReturn(List.of(item));
        when(notifications.countUnread(7)).thenReturn(1).thenReturn(0);
        when(notifications.markAsRead(11, 7)).thenReturn(true);

        mvc.perform(get("/api/notifications").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(11))
                .andExpect(jsonPath("$[0].eventTitle").value("Jazz Night"))
                .andExpect(jsonPath("$[0].read").value(false));

        mvc.perform(get("/api/notifications/unread-count").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(1));

        var csrf = csrf(session);
        mvc.perform(post("/api/notifications/11/read").session(session).header(csrf.header(), csrf.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(0));

        var csrf2 = csrf(session);
        mvc.perform(post("/api/notifications/read-all").session(session).header(csrf2.header(), csrf2.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(0));
        verify(notifications).markAllAsRead(7);
    }

    @Test
    void markingMissingNotificationReturnsNotFound() throws Exception {
        var session = userSession();
        when(notifications.markAsRead(999, 7)).thenReturn(false);
        var csrf = csrf(session);

        mvc.perform(post("/api/notifications/999/read").session(session).header(csrf.header(), csrf.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void sseStreamPushesRealTimeNotificationsForSubscribedUserOnly() throws Exception {
        var session = userSession();
        when(notifications.countUnread(7)).thenReturn(0);

        var result = mvc.perform(get("/api/notifications/stream").session(session))
                .andExpect(status().isOk())
                .andExpect(request().asyncStarted())
                .andReturn();

        var ownNotification = new Notification(21, 7, 3, "Jazz Night",
                "\"Jazz Night\" — Venue updated to Gulshan Grounds (Gulshan).",
                false, LocalDateTime.of(2026, 11, 16, 11, 0));
        var otherNotification = new Notification(22, 8, 3, "Jazz Night",
                "\"Jazz Night\" — Venue updated.", false, LocalDateTime.of(2026, 11, 16, 11, 0));

        publisher.publishEvent(new NotificationCreatedEvent(otherNotification));
        publisher.publishEvent(new NotificationCreatedEvent(ownNotification));

        String body = result.getResponse().getContentAsString();
        assertTrue(body.contains("event:connected"), "initial connected SSE event expected");
        assertTrue(body.contains("event:notification"), "real-time notification SSE event expected");
        assertTrue(body.contains("Gulshan Grounds"));
        assertFalse(body.contains("\"userId\":8"), "other user's notifications must not leak into stream");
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
