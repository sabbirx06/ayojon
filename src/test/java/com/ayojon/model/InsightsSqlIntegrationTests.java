package com.ayojon.model;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import static org.junit.jupiter.api.Assertions.*;

/** Executes production SQL on an isolated H2 database, never the configured shared datasource.
 * PostgreSQL compatibility mode is useful regression coverage, not a production PostgreSQL test.
 */
class InsightsSqlIntegrationTests {
    private Connection connection;
    private JdbcTemplate jdbc;
    private InsightsRepository insights;

    @BeforeEach
    void fixture() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL", "sa", "");
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
        insights = new InsightsRepository(jdbc);
        // Reuse the real table definitions; deliberately do not execute production seed INSERTs.
        String schema;
        try (var resource = getClass().getResourceAsStream("/schema.sql")) {
            assertNotNull(resource);
            schema = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
        var tables = Pattern.compile("CREATE TABLE IF NOT EXISTS[\\s\\S]*?;").matcher(schema);
        while (tables.find()) jdbc.execute(tables.group());
        jdbc.update("INSERT INTO users(user_id,name,email,password_hash) VALUES "
                + "(1,'One','one@example.invalid','unused'),(2,'Two','two@example.invalid','unused'),"
                + "(3,'Empty','empty@example.invalid','unused')");
        jdbc.update("INSERT INTO event_category(category_id,category_name) VALUES(1,'Music'),(2,'Art'),(3,'Sport')");
        event(1, 1, "PUBLISHED", "2099-01-01");
        event(2, 1, "PUBLISHED", "2099-01-01");
        event(3, 2, "PUBLISHED", "2099-01-01");
        event(4, 1, "PUBLISHED", "2099-12-01");
        event(5, 2, "PUBLISHED", "2099-02-01");
        event(6, 1, "PUBLISHED", "2000-01-01");
        event(7, 1, "PENDING", "2099-01-01");
        event(8, 1, "PUBLISHED", "2099-01-01");
        event(9, 3, "PUBLISHED", "2099-01-01");
        event(10, 3, "PUBLISHED", "2099-01-01");
        jdbc.update("INSERT INTO collection(collection_id,user_id,collection_name) VALUES "
                + "(1,1,'Mine'),(2,1,'Same bookmark again'),(3,2,'Someone else')");
        jdbc.update("INSERT INTO collection_event(collection_id,event_id) VALUES (1,1),(2,1),(1,2),(1,3),(3,9)");
        jdbc.update("INSERT INTO attendance(user_id,event_id) VALUES(1,8),(2,4)");
    }

    private void event(int id, int category, String status, String day) {
        jdbc.update("""
                INSERT INTO event(event_id,organizer_id,category_id,title,area,venue_name,venue_address,
                    latitude,longitude,start_time,end_time,base_price,status)
                VALUES(?,1,?,?,'Gulshan','Hall','Road',23.79,90.41,?,?,150,?)
                """, id, category, "Event " + id,
                java.sql.Timestamp.valueOf(day + " 18:00:00"), java.sql.Timestamp.valueOf(day + " 20:00:00"), status);
    }

    @AfterEach
    void close() throws Exception {
        if (connection != null) connection.close();
    }

    @Test
    void realQueryUsesCategoryAffinityAndExcludesSavedAttendedExpiredAndPending() {
        var rows = insights.recommendationsForUser(1);
        assertEquals(java.util.List.of(4,5), rows.stream().map(EventSummary::id).toList());
        assertEquals("Music", rows.getFirst().category());
        assertEquals(23.79, rows.getFirst().latitude());
        assertEquals(150, rows.getFirst().price().intValue());
        assertEquals(java.util.List.of(10), insights.recommendationsForUser(2).stream().map(EventSummary::id).toList());
        assertTrue(insights.recommendationsForUser(3).isEmpty());
    }

    @Test
    void duplicateCollectionMembershipDoesNotInflateAffinityOrDuplicateCards() {
        // Equal distinct save counts now: one Music save and one Art save.
        jdbc.update("DELETE FROM collection_event WHERE event_id=2");
        assertEquals(java.util.List.of(2,5,4), insights.recommendationsForUser(1).stream().map(EventSummary::id).toList());
    }

    @Test
    void recommendationsLimitAndTieBreakAreDeterministic() {
        for (int id=20; id<36; id++) event(id,1,"PUBLISHED","2099-02-01");
        assertEquals(java.util.stream.IntStream.range(20,32).boxed().toList(),
                insights.recommendationsForUser(1).stream().map(EventSummary::id).toList());
    }

    @Test
    void heatmapIsPersonalAndOmitsInvalidCoordinates() {
        assertEquals(java.util.List.of(8), insights.heatmapForUser(1).stream().map(HeatmapPoint::eventId).toList());
        assertEquals(1, insights.heatmapForUser(1).getFirst().checkInCount());
        assertEquals(java.util.List.of(4), insights.heatmapForUser(2).stream().map(HeatmapPoint::eventId).toList());
        assertTrue(insights.heatmapForUser(3).isEmpty());
        jdbc.update("UPDATE event SET latitude=91 WHERE event_id=8");
        assertTrue(insights.heatmapForUser(1).isEmpty());
    }
}
