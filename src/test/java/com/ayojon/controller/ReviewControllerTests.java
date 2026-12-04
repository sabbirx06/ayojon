package com.ayojon.controller;

import com.ayojon.config.SecurityConfig;
import com.ayojon.model.AttendanceRepository;
import com.ayojon.model.EventChangeNotifier;
import com.ayojon.model.EventDetails;
import com.ayojon.model.EventRepository;
import com.ayojon.model.Review;
import com.ayojon.model.ReviewRepository;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({ReviewController.class, EventController.class, AuthController.class})
@Import({SecurityConfig.class, ReviewControllerTests.TestSecurity.class})
class ReviewControllerTests {
    @TestConfiguration
    @EnableWebSecurity
    static class TestSecurity {}

    @Autowired MockMvc mvc;
    @MockitoBean ReviewRepository reviews;
    @MockitoBean EventRepository events;
    @MockitoBean AttendanceRepository attendance;
    @MockitoBean UserRepository users;
    @MockitoBean EventChangeNotifier notifier;

    @Test
    void unauthenticatedUserCannotReadOrPublishReviews() throws Exception {
        mvc.perform(get("/api/events/3/reviews")).andExpect(status().isUnauthorized());
        var csrf = csrf(new MockHttpSession());
        mvc.perform(post("/api/events/3/reviews")
                .session(csrf.session()).header(csrf.header(), csrf.token())
                .contentType("application/json")
                .content("{\"rating\":5,\"reviewText\":\"Great!\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(reviews, events, attendance);
    }

    @Test
    void userWhoDidNotAttendCannotPublishReview() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.of(publishedEvent()));
        when(attendance.isUserCheckedIn(7, 3)).thenReturn(false);

        var csrf = csrf(session);
        mvc.perform(post("/api/events/3/reviews")
                .session(session).header(csrf.header(), csrf.token())
                .contentType("application/json")
                .content("{\"rating\":5,\"reviewText\":\"Loved it\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("You can only publish a review after attending (checking in to) this event."));
        verifyNoInteractions(reviews);
    }

    @Test
    void attendedUserCanPublishRatingAndBriefReview() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.of(publishedEvent()));
        when(attendance.isUserCheckedIn(7, 3)).thenReturn(true);
        when(reviews.create(7, 3, 5, "Awesome sound and warm atmosphere!", "Normal User"))
                .thenReturn(Optional.of(new Review(12, 3, 7, "Normal User", 5,
                        "Awesome sound and warm atmosphere!", LocalDateTime.of(2026, 11, 21, 10, 0))));

        var csrf = csrf(session);
        mvc.perform(post("/api/events/3/reviews")
                .session(session).header(csrf.header(), csrf.token())
                .contentType("application/json")
                .content("{\"rating\":5,\"reviewText\":\"  Awesome sound and warm atmosphere!  \"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(12))
                .andExpect(jsonPath("$.rating").value(5))
                .andExpect(jsonPath("$.reviewerName").value("Normal User"))
                .andExpect(jsonPath("$.reviewText").value("Awesome sound and warm atmosphere!"));
    }

    @Test
    void duplicateReviewReturnsConflict() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.of(publishedEvent()));
        when(attendance.isUserCheckedIn(7, 3)).thenReturn(true);
        when(reviews.create(7, 3, 4, "Good time", "Normal User")).thenReturn(Optional.empty());

        var csrf = csrf(session);
        mvc.perform(post("/api/events/3/reviews")
                .session(session).header(csrf.header(), csrf.token())
                .contentType("application/json")
                .content("{\"rating\":4,\"reviewText\":\"Good time\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("You have already reviewed this event."));
    }

    @Test
    void invalidRatingOrBlankOrOversizedReviewReturnsBadRequest() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.of(publishedEvent()));
        when(attendance.isUserCheckedIn(7, 3)).thenReturn(true);

        for (String payload : List.of(
                "{\"rating\":0,\"reviewText\":\"Nice\"}",
                "{\"rating\":6,\"reviewText\":\"Nice\"}",
                "{\"rating\":null,\"reviewText\":\"Nice\"}",
                "{\"rating\":4,\"reviewText\":\"   \"}",
                "{\"rating\":4,\"reviewText\":\"" + "a".repeat(501) + "\"}")) {
            var csrf = csrf(session);
            mvc.perform(post("/api/events/3/reviews")
                    .session(session).header(csrf.header(), csrf.token())
                    .contentType("application/json")
                    .content(payload))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(reviews);
    }

    @Test
    void listReviewsComputesAverageCountsAndEligibility() throws Exception {
        var session = userSession();
        when(events.findPublicById(3)).thenReturn(Optional.of(publishedEvent()));
        when(attendance.isUserCheckedIn(7, 3)).thenReturn(true);
        when(reviews.hasUserReviewed(7, 3)).thenReturn(false);
        when(reviews.findByEventId(3)).thenReturn(List.of(
                new Review(1, 3, 8, "Amina", 5, "Fantastic!", LocalDateTime.of(2026, 11, 21, 10, 0)),
                new Review(2, 3, 9, "Rafiq", 4, "Good vibes", LocalDateTime.of(2026, 11, 21, 11, 0))));

        mvc.perform(get("/api/events/3/reviews").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.averageRating").value(4.5))
                .andExpect(jsonPath("$.totalReviews").value(2))
                .andExpect(jsonPath("$.ratingCounts['5']").value(1))
                .andExpect(jsonPath("$.ratingCounts['4']").value(1))
                .andExpect(jsonPath("$.canReview").value(true))
                .andExpect(jsonPath("$.hasReviewed").value(false))
                .andExpect(jsonPath("$.reviews.length()").value(2));
    }

    @Test
    void unpublishedOrMissingEventReturnsNotFound() throws Exception {
        var session = userSession();
        when(events.findPublicById(99)).thenReturn(Optional.empty());

        mvc.perform(get("/api/events/99/reviews").session(session))
                .andExpect(status().isNotFound());
        verifyNoInteractions(reviews);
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
