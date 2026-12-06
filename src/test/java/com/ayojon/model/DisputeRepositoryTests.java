package com.ayojon.model;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.AdditionalMatchers.not;
import static org.mockito.Mockito.*;

/** F3 (Nora): the SQL behind user dispute reports, and the fixed list of reasons. */
class DisputeRepositoryTests {
    private JdbcTemplate jdbc;
    private DisputeRepository repository;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        repository = new DisputeRepository(jdbc);
    }

    @Test
    void createInsertsAPendingReportWithParametersAndReturnsItsId() {
        when(jdbc.queryForObject(contains("INSERT INTO dispute_report"), eq(Integer.class),
                eq(7), eq(3), eq("Spam or duplicate listing"), eq("Posted five times today.")))
                .thenReturn(41);

        assertEquals(41, repository.create(7, 3, "Spam or duplicate listing", "Posted five times today."));
    }

    @Test
    void hasOpenReportOnlyCountsPendingAndUnderReview() {
        when(jdbc.queryForObject(contains("status IN ('PENDING', 'UNDER_REVIEW')"), eq(Boolean.class), eq(7), eq(3)))
                .thenReturn(true);

        assertTrue(repository.hasOpenReport(7, 3));
        assertFalse(repository.hasOpenReport(7, 4));
    }

    @Test
    void countSinceMeasuresTheLastFewHoursOfOneReporter() {
        when(jdbc.queryForObject(contains("reporter_id = ?"), eq(Integer.class), eq(7), eq(24))).thenReturn(3);

        assertEquals(3, repository.countSince(7, 24));
    }

    @Test
    @SuppressWarnings("unchecked")
    void findByReporterFiltersOnTheReporterAndFindAllDoesNot() {
        var report = new DisputeReport(41, 7, "Normal User", 3, "Jazz Night", "Other", "details here", "PENDING", "2026-12-05 09:30:00");
        when(jdbc.query(contains("WHERE dr.reporter_id = ?"), any(RowMapper.class), eq(7))).thenReturn(List.of(report));
        when(jdbc.query(not(contains("WHERE")), any(RowMapper.class))).thenReturn(List.of(report, report));

        assertEquals(List.of(report), repository.findByReporter(7));
        assertEquals(2, repository.findAll().size());
    }

    @Test
    void everyReasonHasAUniqueLabelThatFitsTheColumn() {
        var labels = new java.util.HashSet<String>();
        for (DisputeReason reason : DisputeReason.values()) {
            assertTrue(reason.label().length() <= 100, "dispute_report.reason_category is VARCHAR(100)");
            assertTrue(labels.add(reason.label()), "duplicate label " + reason.label());
        }
        // F3 asks for spam, counterfeit listings and inaccurate venue details.
        assertEquals("Spam or duplicate listing", DisputeReason.SPAM.label());
        assertEquals("Counterfeit or fake listing", DisputeReason.COUNTERFEIT.label());
        assertEquals("Inaccurate venue details", DisputeReason.INACCURATE_VENUE.label());
    }

    @Test
    void reasonCodesIgnoreCaseAndSpacesAndRejectUnknownValues() {
        assertEquals(Optional.of(DisputeReason.SPAM), DisputeReason.fromCode(" spam "));
        assertEquals(Optional.of(DisputeReason.INACCURATE_VENUE), DisputeReason.fromCode("INACCURATE_VENUE"));
        assertTrue(DisputeReason.fromCode("Spam or duplicate listing").isEmpty(), "the form sends codes, not labels");
        assertTrue(DisputeReason.fromCode("").isEmpty());
        assertTrue(DisputeReason.fromCode(null).isEmpty());
    }
}
