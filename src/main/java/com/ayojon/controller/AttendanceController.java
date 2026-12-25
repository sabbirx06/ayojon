package com.ayojon.controller;

import com.ayojon.model.Attendance;
import com.ayojon.model.AttendanceRepository;
import com.ayojon.model.Badge;
import com.ayojon.model.BadgeRepository;
import com.ayojon.model.LeaderboardEntry;
import com.ayojon.model.UserRepository;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** F3 (Sabbir): check-in, points, badges and the leaderboard. */
@RestController
@RequestMapping("/api/attendance")
public class AttendanceController {

    private static final int LEADERBOARD_SIZE = 10;

    private final AttendanceRepository attendance;
    private final UserRepository users;
    private final BadgeRepository badges;

    public AttendanceController(AttendanceRepository attendance, UserRepository users, BadgeRepository badges) {
        this.attendance = attendance;
        this.users = users;
        this.badges = badges;
    }

    /** The JSON the browser sends when checking in: {"eventId": 12}. */
    public record CheckIn(Integer eventId) {}

    // ==================== Check-in ====================

    /** Transactional: the check-in and its points are saved together, or not at all. */
    @Transactional
    @PostMapping("/check-in")
    @ResponseStatus(HttpStatus.CREATED)
    public Attendance checkIn(@RequestBody CheckIn request, Principal principal) {
        checkEventId(request.eventId());
        int userId = CurrentUser.findId(principal, users);

        Optional<Attendance> saved;
        try {
            saved = attendance.recordCheckIn(userId, request.eventId());
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The user or event no longer exists.");
        }

        if (saved.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Already checked in.");
        }

        Attendance checkIn = saved.get();
        badges.awardAttendancePointsAndBadges(userId, checkIn.id());
        return checkIn;
    }

    /** Has the logged-in user already checked in to this event? */
    @GetMapping("/events/{eventId}/status")
    public Map<String, Boolean> status(@PathVariable int eventId, Principal principal) {
        checkEventId(eventId);
        int userId = CurrentUser.findId(principal, users);
        return Map.of("checkedIn", attendance.isUserCheckedIn(userId, eventId));
    }

    /** How many people checked in to this event. */
    @GetMapping("/events/{eventId}/count")
    public Map<String, Integer> count(@PathVariable int eventId) {
        checkEventId(eventId);
        return Map.of("eventId", eventId, "attendanceCount", attendance.countByEventId(eventId));
    }

    // ==================== History ====================

    @GetMapping("/me")
    public List<Attendance> myHistory(Principal principal) {
        return attendance.findByUserId(CurrentUser.findId(principal, users));
    }

    /** Event names for the history list. */
    @GetMapping("/events")
    public List<AttendanceRepository.EventChoice> events(Principal principal) {
        CurrentUser.findId(principal, users); // only to make sure the account still exists
        return attendance.findPublishedEvents();
    }

    // ==================== Badges and leaderboard ====================

    @GetMapping("/leaderboard")
    public List<LeaderboardEntry> leaderboard() {
        return badges.getLeaderboard(LEADERBOARD_SIZE);
    }

    @GetMapping("/badges")
    public List<Badge> allBadges() {
        return badges.findAllBadges();
    }

    @GetMapping("/badges/me")
    public List<Badge> myBadges(Principal principal) {
        return badges.findBadgesByUserId(CurrentUser.findId(principal, users));
    }

    private void checkEventId(Integer eventId) {
        if (eventId == null || eventId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A positive eventId is required.");
        }
    }
}
