package com.ayojon.model;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReviewRepositoryTests {
    private JdbcTemplate jdbc;
    private ReviewRepository repository;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        repository = new ReviewRepository(jdbc);
    }

    @Test
    void createInsertsReviewAndReturnsCreatedRecord() {
        var created = new Review(1, 3, 7, "Test User", 5, "Great acoustics!", LocalDateTime.now());
        when(jdbc.query(contains("INSERT INTO review"), any(RowMapper.class),
                eq(7), eq(3), eq(5), eq("Great acoustics!")))
                .thenReturn(List.of(created));

        var result = repository.create(7, 3, 5, "Great acoustics!", "Test User");
        assertTrue(result.isPresent());
        assertEquals(5, result.get().rating());
        assertEquals("Test User", result.get().reviewerName());
    }

    @Test
    void duplicateReviewReturnsEmpty() {
        when(jdbc.query(contains("INSERT INTO review"), any(RowMapper.class),
                eq(7), eq(3), eq(4), eq("Nice")))
                .thenThrow(new DuplicateKeyException("duplicate"));

        assertTrue(repository.create(7, 3, 4, "Nice", "Test User").isEmpty());
    }

    @Test
    void findByEventIdAndHasUserReviewedQueryReviewTable() {
        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq(7), eq(3))).thenReturn(true);
        assertTrue(repository.hasUserReviewed(7, 3));

        repository.findByEventId(3);
        verify(jdbc).query(contains("FROM review r"), any(RowMapper.class), eq(3), eq(100));
    }
}
