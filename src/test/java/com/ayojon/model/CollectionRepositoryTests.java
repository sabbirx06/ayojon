package com.ayojon.model;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CollectionRepositoryTests {
    @Test
    void userLockRequiresTheCallersTransactionAndSharesTheWishlistKey() throws Exception {
        var method = assertDoesNotThrow(() -> CollectionRepository.class.getMethod("lockUser", int.class),
                "custom collections and wishlists must use the same per-user transaction lock");
        var transaction = method.getAnnotation(org.springframework.transaction.annotation.Transactional.class);
        assertNotNull(transaction);
        assertEquals(org.springframework.transaction.annotation.Propagation.MANDATORY, transaction.propagation(),
                "a standalone lock transaction would release the lock before validation and writing");
        var jdbc = mock(JdbcTemplate.class);
        method.invoke(new CollectionRepository(jdbc), 7);
        verify(jdbc).query(eq("SELECT pg_advisory_xact_lock(?, ?)"), any(org.springframework.jdbc.core.ResultSetExtractor.class),
                eq(CollectionRepository.WISHLIST_LOCK), eq(7));
    }

    @Test
    void externalUserLockCannotStartAndImmediatelyEndItsOwnTransaction() {
        var datasource = mock(javax.sql.DataSource.class);
        var jdbc = mock(JdbcTemplate.class);
        var transactions = new org.springframework.transaction.interceptor.TransactionInterceptor();
        transactions.setTransactionManager(new org.springframework.jdbc.datasource.DataSourceTransactionManager(datasource));
        transactions.setTransactionAttributeSource(
                new org.springframework.transaction.annotation.AnnotationTransactionAttributeSource());
        var proxy = new org.springframework.aop.framework.ProxyFactory(new CollectionRepository(jdbc));
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(transactions);
        var repository = (CollectionRepository) proxy.getProxy();
        assertThrows(org.springframework.transaction.IllegalTransactionStateException.class, () -> repository.lockUser(7));
        verifyNoInteractions(jdbc, datasource);
    }

    @Test
    void wishlistLocksBeforeLookingUpOrCreatingItsCollection() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(7), eq("Wishlist"))).thenReturn(100);
        assertEquals(100, new CollectionRepository(jdbc).wishlistId(7));
        var ordered = inOrder(jdbc);
        ordered.verify(jdbc).query(eq("SELECT pg_advisory_xact_lock(?, ?)"), any(org.springframework.jdbc.core.ResultSetExtractor.class),
                eq(CollectionRepository.WISHLIST_LOCK), eq(7));
        ordered.verify(jdbc).query(eq(CollectionRepository.FIND_WISHLIST),
                any(org.springframework.jdbc.core.RowMapper.class), eq(7), eq("Wishlist"));
        ordered.verify(jdbc).queryForObject(anyString(), eq(Integer.class), eq(7), eq("Wishlist"));
    }

    @Test
    void trendingCountsDistinctUsersInTheLast7DaysOfUpcomingPublishedEvents() {
        String sql = CollectionRepository.TRENDING;
        assertTrue(sql.contains("COUNT(DISTINCT col.user_id) AS weekly_saves"), "one person saving twice counts once");
        assertTrue(sql.contains("ce.saved_at >= LOCALTIMESTAMP - make_interval(days => ?)"));
        assertTrue(sql.contains("e.status = ?"));
        assertTrue(sql.contains("e.end_time >= (now() AT TIME ZONE 'Asia/Dhaka')"), "ended events are not trending");
        assertTrue(sql.contains("ORDER BY s.weekly_saves DESC, e.start_time, e.event_id"));
        assertFalse(sql.contains("is_private"), "saves in private collections count too (only the total is shown)");
    }

    @Test
    void eventQueriesSelectTheLocationTheEventCardReads() {
        for (String sql : new String[] {CollectionRepository.TRENDING, CollectionRepository.EVENTS_IN}) {
            assertTrue(sql.contains("e.latitude, e.longitude"), "nearby events (F1) reads them for every card");
        }
    }

    @Test
    void trendingBindsDaysStatusAndLimit() {
        var jdbc = mock(JdbcTemplate.class);
        new CollectionRepository(jdbc).trending(12);
        verify(jdbc).query(eq(CollectionRepository.TRENDING), any(RowCallbackHandler.class), eq(7), eq("PUBLISHED"), eq(12));
    }

    @Test
    void onlyPublishedEventsAreSaveable() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq(5), eq("PUBLISHED"))).thenReturn(true);
        assertTrue(new CollectionRepository(jdbc).isSaveable(5));
        verify(jdbc).queryForObject("SELECT EXISTS (SELECT 1 FROM event WHERE event_id = ? AND status = ?)", Boolean.class, 5, "PUBLISHED");
    }

    @Test
    void savingTwiceDoesNothingTheSecondTime() {
        var jdbc = mock(JdbcTemplate.class);
        new CollectionRepository(jdbc).addEvent(100, 3);
        verify(jdbc).update("INSERT INTO collection_event(collection_id, event_id) VALUES (?, ?) ON CONFLICT DO NOTHING", 100, 3);
    }

    @Test
    void changesAreLimitedToTheOwnersCollections() {
        var jdbc = mock(JdbcTemplate.class);
        var repository = new CollectionRepository(jdbc);
        repository.update(7, 101, "Trips", true);
        repository.delete(7, 101);
        verify(jdbc).update("UPDATE collection SET collection_name = ?, is_private = ? WHERE collection_id = ? AND user_id = ?",
                "Trips", true, 101, 7);
        verify(jdbc).update("DELETE FROM collection WHERE collection_id = ? AND user_id = ?", 101, 7);
    }

    @Test
    void collectionQueriesKnowWhichOneIsTheWishlist() {
        assertTrue(CollectionRepository.COLLECTION_SELECT.contains("w.collection_name = ?) AS wishlist_id"));
        assertTrue(CollectionRepository.FIND_WISHLIST.contains("ORDER BY collection_id LIMIT 1"),
                "if there were ever two, the oldest is the wishlist");
    }

    @Test
    void savedEventStaysButIsHiddenWhenNoLongerPublished() throws Exception {
        var row = mock(ResultSet.class);
        when(row.getInt("event_id")).thenReturn(4);
        when(row.getString("title")).thenReturn("Cancelled Fair");
        when(row.getString("status")).thenReturn("CANCELLED");
        when(row.getTimestamp("saved_at")).thenReturn(Timestamp.valueOf(LocalDateTime.of(2026, 11, 19, 10, 0)));
        var saved = CollectionRepository.toSavedEvent(row);
        assertFalse(saved.available());
        assertNull(saved.event(), "no details of an unpublished event");
        assertEquals("Cancelled Fair", saved.title());
    }

    @Test
    void publishedSavedEventCarriesItsCard() throws Exception {
        var row = mock(ResultSet.class);
        when(row.getInt("event_id")).thenReturn(3);
        when(row.getString("title")).thenReturn("Jazz Night");
        when(row.getString("status")).thenReturn("PUBLISHED");
        when(row.getString("category_name")).thenReturn("Music");
        when(row.getBigDecimal("base_price")).thenReturn(BigDecimal.ZERO);
        when(row.getBoolean("is_verified")).thenReturn(true);
        var saved = CollectionRepository.toSavedEvent(row);
        assertTrue(saved.available());
        assertEquals("Jazz Night", saved.event().title());
        assertTrue(saved.event().verified());
    }

    @Test
    void wishlistFlagComesFromTheRow() throws Exception {
        var row = mock(ResultSet.class);
        when(row.getInt("collection_id")).thenReturn(100);
        when(row.getInt("wishlist_id")).thenReturn(100);
        when(row.getString("collection_name")).thenReturn("Wishlist");
        when(row.getBoolean("is_private")).thenReturn(true);
        when(row.getInt("event_count")).thenReturn(2);
        assertEquals(new EventCollection(100, "Wishlist", true, true, 2), CollectionRepository.toCollection(row));
    }
}
