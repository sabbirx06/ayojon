package com.ayojon.model;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EventFollowRepositoryTests {
    private JdbcTemplate jdbc;
    private EventFollowRepository repository;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        repository = new EventFollowRepository(jdbc);
    }

    @Test
    void followAndUnfollowUseParameterizedQueries() {
        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq(7), eq(12))).thenReturn(false);
        repository.follow(7, 12);
        verify(jdbc).update("INSERT INTO event_follow(user_id, event_id) VALUES (?, ?)", 7, 12);

        repository.unfollow(7, 12);
        verify(jdbc).update("DELETE FROM event_follow WHERE user_id = ? AND event_id = ?", 7, 12);
    }

    @Test
    void isFollowingAndCountFollowersHandleResults() {
        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq(7), eq(12))).thenReturn(true);
        when(jdbc.queryForObject(contains("SELECT COUNT(*)"), eq(Integer.class), eq(12))).thenReturn(4);

        assertTrue(repository.isFollowing(7, 12));
        assertEquals(4, repository.countFollowers(12));
    }

    @Test
    void findFollowedByUserIdQueriesEventFollowJoin() {
        repository.findFollowedByUserId(7);
        verify(jdbc).query(contains("FROM event_follow ef"), any(RowMapper.class), eq(7));
    }
}
