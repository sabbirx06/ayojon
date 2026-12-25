package com.ayojon.controller;

import com.ayojon.model.AttendanceAnalytics;
import com.ayojon.model.EventSummary;
import com.ayojon.model.HeatmapPoint;
import com.ayojon.model.InsightsRepository;
import com.ayojon.model.UserRepository;
import java.security.Principal;
import java.util.List;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/insights")
public class InsightsController {
    private final InsightsRepository insights;
    private final UserRepository users;

    public InsightsController(InsightsRepository insights, UserRepository users) {
        this.insights = insights;
        this.users = users;
    }

    @GetMapping("/recommendations")
    public List<EventSummary> recommendations(Principal principal) {
        return insights.recommendationsForUser(currentUserId(principal));
    }

    @GetMapping("/heatmap")
    public List<HeatmapPoint> heatmap(Principal principal) {
        return insights.heatmapForUser(currentUserId(principal));
    }

    @GetMapping("/analytics")
    public AttendanceAnalytics analytics(Principal principal) {
        return insights.analyticsForUser(currentUserId(principal));
    }

    public record Unavailable(String message) {}

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Unavailable> unavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new Unavailable("Insights are temporarily unavailable."));
    }

    private int currentUserId(Principal principal) {
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED)).id();
    }
}
