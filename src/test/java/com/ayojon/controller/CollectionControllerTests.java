package com.ayojon.controller;

import com.ayojon.config.SecurityConfig;
import com.ayojon.model.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.security.Principal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import javax.sql.DataSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({CollectionController.class, TrendingController.class, AuthController.class})
@Import({SecurityConfig.class, CollectionControllerTests.TestSecurity.class})
class CollectionControllerTests {
    @TestConfiguration
    @EnableWebSecurity
    static class TestSecurity {}

    static final int ME = 7;
    static final int OTHER = 8;
    static final int WISHLIST = 100;
    static final int TRIPS = 101;

    @Autowired MockMvc mvc;
    @MockitoBean CollectionRepository collections;
    @MockitoBean UserRepository users;

    @BeforeEach
    void loggedInUsers() {
        when(users.findByEmail("me@example.com")).thenReturn(Optional.of(new User(ME, "Me", "me@example.com", "USER", 0, "hash")));
        when(collections.wishlistId(ME)).thenReturn(WISHLIST);
        when(collections.findOwned(ME, WISHLIST)).thenReturn(Optional.of(new EventCollection(WISHLIST, "Wishlist", true, true, 1)));
        when(collections.findOwned(ME, TRIPS)).thenReturn(Optional.of(new EventCollection(TRIPS, "Trips", false, false, 2)));
        when(collections.isSaveable(3)).thenReturn(true);
    }

    // ---------------------------------------------------------------- access

    @Test
    void everyUrlNeedsALogin() throws Exception {
        mvc.perform(get("/api/collections")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/collections/101")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/collections/saved-events")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/events/trending")).andExpect(status().isUnauthorized());
        verifyNoInteractions(collections);
    }

    @Test
    void changesNeedTheCsrfToken() throws Exception {
        mvc.perform(me(put("/api/collections/wishlist/events/3"))).andExpect(status().isForbidden());
        mvc.perform(me(post("/api/collections").contentType("application/json").content("{\"name\":\"Trips\"}")))
                .andExpect(status().isForbidden());
        verify(collections, never()).addEvent(anyInt(), anyInt());
        verify(collections, never()).create(anyInt(), any(), anyBoolean());
    }

    // ---------------------------------------------------------------- collections

    @Test
    void listCreatesTheWishlistAndPutsItFirst() throws Exception {
        when(collections.findByUser(ME)).thenReturn(List.of(
                new EventCollection(WISHLIST, "Wishlist", true, true, 1), new EventCollection(TRIPS, "Trips", false, false, 2)));
        mvc.perform(me(get("/api/collections")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].wishlist").value(true))
                .andExpect(jsonPath("$[0].isPrivate").value(true))
                .andExpect(jsonPath("$[1].name").value("Trips"))
                .andExpect(jsonPath("$[1].eventCount").value(2));
        verify(collections).wishlistId(ME);
    }

    @Test
    void createKeepsValidationAndInsertionInOneTransaction() throws Exception {
        var method = CollectionController.class.getMethod("create", CollectionController.CollectionRequest.class,
                java.security.Principal.class);
        var transaction = method.getAnnotation(org.springframework.transaction.annotation.Transactional.class);
        org.junit.jupiter.api.Assertions.assertNotNull(transaction,
                "the per-user transaction lock must survive validation until the insert commits");
        org.junit.jupiter.api.Assertions.assertEquals(org.springframework.transaction.annotation.Propagation.REQUIRED,
                transaction.propagation());
        org.junit.jupiter.api.Assertions.assertFalse(transaction.readOnly());
    }

    @Test
    void createTrimsTheNameAndReturnsTheCollection() throws Exception {
        when(collections.create(ME, "Food spots", true)).thenReturn(102);
        when(collections.findOwned(ME, 102)).thenReturn(Optional.of(new EventCollection(102, "Food spots", true, false, 0)));
        mvc.perform(withCsrf(post("/api/collections"), "{\"name\":\"  Food   spots \",\"isPrivate\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(102))
                .andExpect(jsonPath("$.name").value("Food spots"))
                .andExpect(jsonPath("$.isPrivate").value(true));
        var ordered = inOrder(collections);
        ordered.verify(collections).lockUser(ME);
        ordered.verify(collections).wishlistId(ME);
        ordered.verify(collections).countByUser(ME);
        ordered.verify(collections).nameTaken(ME, "Food spots", 0);
        ordered.verify(collections).create(ME, "Food spots", true);
        ordered.verify(collections).findOwned(ME, 102);
    }

    @Test
    void invalidNamesGetAReadableMessage() throws Exception {
        for (String body : List.of("{\"name\":\"   \"}", "{}")) {
            mvc.perform(withCsrf(post("/api/collections"), body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Give the collection a name."));
        }
        mvc.perform(withCsrf(post("/api/collections"), "{\"name\":\"" + "a".repeat(101) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Collection names can be at most 100 characters."));
        mvc.perform(withCsrf(post("/api/collections"), "{\"name\":\"wishLIST\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("\"Wishlist\" is the name of your saved-events list. Choose another name."));
        verify(collections, never()).create(anyInt(), any(), anyBoolean());
    }

    @Test
    void duplicateNameAndTooManyCollectionsAreRefused() throws Exception {
        when(collections.nameTaken(ME, "Trips", 0)).thenReturn(true);
        mvc.perform(withCsrf(post("/api/collections"), "{\"name\":\"Trips\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("You already have a collection with this name."));
        when(collections.countByUser(ME)).thenReturn(50);
        mvc.perform(withCsrf(post("/api/collections"), "{\"name\":\"Another\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("You can have at most 50 collections."));
        verify(collections, never()).create(anyInt(), any(), anyBoolean());
    }

    @Test
    void renameHoldsTheUserLockThroughValidationAndWriting() throws Exception {
        var method = CollectionController.class.getMethod("update", int.class,
                CollectionController.CollectionRequest.class, java.security.Principal.class);
        var transaction = method.getAnnotation(org.springframework.transaction.annotation.Transactional.class);
        org.junit.jupiter.api.Assertions.assertNotNull(transaction,
                "renaming must not release the user lock before uniqueness validation and updating");
        org.junit.jupiter.api.Assertions.assertEquals(org.springframework.transaction.annotation.Propagation.REQUIRED,
                transaction.propagation());
        org.junit.jupiter.api.Assertions.assertFalse(transaction.readOnly());
        when(collections.update(ME, TRIPS, "Road trips", false)).thenReturn(true);
        mvc.perform(withCsrf(put("/api/collections/101"), "{\"name\":\"Road trips\"}"))
                .andExpect(status().isOk());
        var ordered = inOrder(collections);
        ordered.verify(collections).lockUser(ME);
        ordered.verify(collections).findOwned(ME, TRIPS);
        ordered.verify(collections).nameTaken(ME, "Road trips", TRIPS);
        ordered.verify(collections).update(ME, TRIPS, "Road trips", false);
        ordered.verify(collections).findOwned(ME, TRIPS);
    }

    @Test
    void renameKeepsPrivacyUnlessItIsGiven() throws Exception {
        when(collections.update(ME, TRIPS, "Road trips", false)).thenReturn(true);
        mvc.perform(withCsrf(put("/api/collections/101"), "{\"name\":\"Road trips\"}")).andExpect(status().isOk());
        verify(collections).update(ME, TRIPS, "Road trips", false);
        when(collections.update(ME, TRIPS, "Road trips", true)).thenReturn(true);
        mvc.perform(withCsrf(put("/api/collections/101"), "{\"name\":\"Road trips\",\"isPrivate\":true}")).andExpect(status().isOk());
        verify(collections).update(ME, TRIPS, "Road trips", true);
    }

    @Test
    void theWishlistCantBeRenamedOrDeleted() throws Exception {
        mvc.perform(withCsrf(put("/api/collections/100"), "{\"name\":\"Mine\",\"isPrivate\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Your wishlist is always private and can't be renamed."));
        mvc.perform(withCsrf(delete("/api/collections/100"), null))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Your wishlist can't be deleted."));
        verify(collections, never()).update(anyInt(), anyInt(), any(), anyBoolean());
        verify(collections, never()).delete(anyInt(), anyInt());
    }

    @Test
    void someoneElsesCollectionLooksMissingAndCantBeChanged() throws Exception {
        when(collections.findOwned(ME, 555)).thenReturn(Optional.empty());
        mvc.perform(withCsrf(put("/api/collections/555"), "{\"name\":\"Mine now\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("This collection could not be found."));
        mvc.perform(withCsrf(delete("/api/collections/555"), null)).andExpect(status().isNotFound());
        mvc.perform(withCsrf(put("/api/collections/555/events/3"), null)).andExpect(status().isNotFound());
        mvc.perform(withCsrf(delete("/api/collections/555/events/3"), null)).andExpect(status().isNotFound());
        verify(collections, never()).update(anyInt(), anyInt(), any(), anyBoolean());
        verify(collections, never()).delete(anyInt(), anyInt());
        verify(collections, never()).addEvent(anyInt(), anyInt());
        verify(collections, never()).removeEvent(anyInt(), anyInt());
    }

    @Test
    void deleteACustomCollection() throws Exception {
        mvc.perform(withCsrf(delete("/api/collections/101"), null)).andExpect(status().isNoContent());
        verify(collections).delete(ME, TRIPS);
    }

    @Test
    void concurrentCreatesRecheckTheLimitAfterTheFirstTransactionCommits() throws Exception {
        try (var race = new CollectionRace(49)) {
            var first = race.executor.submit(() -> race.controller.create(
                    new CollectionController.CollectionRequest("First", false), race.principal));
            assertTrue(race.firstWrite.await(5, TimeUnit.SECONDS));
            var second = race.executor.submit(() -> race.controller.create(
                    new CollectionController.CollectionRequest("Second", false), race.principal));
            assertTrue(race.secondLockAttempt.await(5, TimeUnit.SECONDS));
            verify(race.repository, times(1)).countByUser(ME);
            race.finishWrite.countDown();
            assertEquals("First", first.get(5, TimeUnit.SECONDS).name());
            var error = assertThrows(ExecutionException.class, () -> second.get(5, TimeUnit.SECONDS));
            var rejected = assertInstanceOf(org.springframework.web.server.ResponseStatusException.class, error.getCause());
            assertEquals(400, rejected.getStatusCode().value());
            assertEquals(50, race.count.get());
            verify(race.repository, times(1)).create(anyInt(), anyString(), anyBoolean());
            verify(race.datasource, times(2)).getConnection();
        }
    }

    @Test
    void concurrentCreateRechecksTheNameAfterARenameCommits() throws Exception {
        try (var race = new CollectionRace(2)) {
            race.rows.put(TRIPS, new EventCollection(TRIPS, "Trips", false, false, 0));
            var first = race.executor.submit(() -> race.controller.update(TRIPS,
                    new CollectionController.CollectionRequest("Shared name", false), race.principal));
            assertTrue(race.firstWrite.await(5, TimeUnit.SECONDS));
            var second = race.executor.submit(() -> race.controller.create(
                    new CollectionController.CollectionRequest("SHARED NAME", false), race.principal));
            assertTrue(race.secondLockAttempt.await(5, TimeUnit.SECONDS));
            verify(race.repository, never()).countByUser(ME);
            race.finishWrite.countDown();
            assertEquals("Shared name", first.get(5, TimeUnit.SECONDS).name());
            var error = assertThrows(ExecutionException.class, () -> second.get(5, TimeUnit.SECONDS));
            var rejected = assertInstanceOf(org.springframework.web.server.ResponseStatusException.class, error.getCause());
            assertEquals(409, rejected.getStatusCode().value());
            verify(race.repository, never()).create(anyInt(), anyString(), anyBoolean());
            verify(race.datasource, times(2)).getConnection();
        }
    }

    /**
     * Real Spring transaction proxies and JdbcTemplate, with a JDBC advisory-lock double instead
     * of a shared PostgreSQL server. Each request gets its own connection; commit/rollback releases
     * its simulated transaction lock. Assertions cover connection binding at every check and write.
     */
    private final class CollectionRace implements AutoCloseable {
        final DataSource datasource = mock(DataSource.class);
        final CollectionRepository repository = mock(CollectionRepository.class);
        final Map<Integer, EventCollection> rows = new ConcurrentHashMap<>();
        final AtomicInteger count;
        final AtomicInteger nextId = new AtomicInteger(102);
        final AtomicInteger lockAttempts = new AtomicInteger();
        final ReentrantLock userLock = new ReentrantLock();
        final CountDownLatch firstWrite = new CountDownLatch(1);
        final CountDownLatch finishWrite = new CountDownLatch(1);
        final CountDownLatch secondLockAttempt = new CountDownLatch(1);
        final ThreadLocal<Connection> requestConnection = new ThreadLocal<>();
        final ExecutorService executor = Executors.newFixedThreadPool(2);
        final Principal principal = () -> "me@example.com";
        final JdbcTemplate jdbc = new JdbcTemplate(datasource);
        final CollectionController controller;

        CollectionRace(int initialCount) throws Exception {
            count = new AtomicInteger(initialCount);
            when(datasource.getConnection()).thenAnswer(invocation -> {
                var connection = mock(Connection.class);
                var statement = mock(PreparedStatement.class);
                when(connection.getAutoCommit()).thenReturn(true);
                when(connection.prepareStatement("SELECT pg_advisory_xact_lock(?, ?)" )).thenReturn(statement);
                when(statement.executeQuery()).thenAnswer(query -> {
                    if (lockAttempts.incrementAndGet() == 2) secondLockAttempt.countDown();
                    userLock.lockInterruptibly();
                    requestConnection.set(connection);
                    return mock(ResultSet.class);
                });
                doAnswer(commit -> { releaseLock(); return null; }).when(connection).commit();
                doAnswer(rollback -> { releaseLock(); return null; }).when(connection).rollback();
                return connection;
            });
            var transactions = new TransactionInterceptor();
            transactions.setTransactionManager(new DataSourceTransactionManager(datasource));
            transactions.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
            var lockProxy = new ProxyFactory(new CollectionRepository(jdbc));
            lockProxy.setProxyTargetClass(true);
            lockProxy.addAdvice(transactions);
            var locks = (CollectionRepository) lockProxy.getProxy();
            doAnswer(invocation -> {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                locks.lockUser(invocation.getArgument(0));
                return null;
            }).when(repository).lockUser(ME);
            when(repository.wishlistId(ME)).thenAnswer(invocation -> { assertLockedConnection(); return WISHLIST; });
            when(repository.countByUser(ME)).thenAnswer(invocation -> { assertLockedConnection(); return count.get(); });
            when(repository.nameTaken(eq(ME), anyString(), anyInt())).thenAnswer(invocation -> {
                assertLockedConnection();
                String name = invocation.getArgument(1);
                int except = invocation.getArgument(2);
                return rows.values().stream().anyMatch(row -> row.id() != except && row.name().equalsIgnoreCase(name));
            });
            when(repository.findOwned(eq(ME), anyInt())).thenAnswer(invocation -> {
                assertLockedConnection();
                return Optional.ofNullable(rows.get(invocation.getArgument(1)));
            });
            when(repository.create(eq(ME), anyString(), anyBoolean())).thenAnswer(invocation -> {
                pauseWrite();
                int id = nextId.getAndIncrement();
                rows.put(id, new EventCollection(id, invocation.getArgument(1), invocation.getArgument(2), false, 0));
                count.incrementAndGet();
                return id;
            });
            when(repository.update(eq(ME), anyInt(), anyString(), anyBoolean())).thenAnswer(invocation -> {
                pauseWrite();
                int id = invocation.getArgument(1);
                rows.put(id, new EventCollection(id, invocation.getArgument(2), invocation.getArgument(3), false, 0));
                return true;
            });
            var proxy = new ProxyFactory(new CollectionController(repository, users));
            proxy.setProxyTargetClass(true);
            proxy.addAdvice(transactions);
            controller = (CollectionController) proxy.getProxy();
        }

        private void assertLockedConnection() {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            assertTrue(userLock.isHeldByCurrentThread(), "validation/write must run while holding the user lock");
            jdbc.execute((ConnectionCallback<Void>) connection -> {
                assertSame(requestConnection.get(), org.springframework.jdbc.datasource.DataSourceUtils.getTargetConnection(connection),
                        "the lock and write must share the transaction connection");
                return null;
            });
        }

        private void pauseWrite() throws InterruptedException {
            assertLockedConnection();
            firstWrite.countDown();
            assertTrue(finishWrite.await(5, TimeUnit.SECONDS), "the test must release the first writer");
        }

        private void releaseLock() {
            if (userLock.isHeldByCurrentThread()) userLock.unlock();
            requestConnection.remove();
        }

        @Override
        public void close() throws InterruptedException {
            finishWrite.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    // ---------------------------------------------------------------- viewing

    @Test
    void ownerSeesTheirCollectionWithAvailableAndUnavailableEvents() throws Exception {
        when(collections.findViewable(ME, TRIPS)).thenReturn(Optional.of(
                new CollectionRepository.Shared(new EventCollection(TRIPS, "Trips", false, false, 2), "Me", true)));
        when(collections.eventsIn(TRIPS)).thenReturn(List.of(
                new SavedEvent(3, "Jazz Night", true, LocalDateTime.of(2026, 11, 20, 10, 0), summary()),
                new SavedEvent(4, "Cancelled Fair", false, LocalDateTime.of(2026, 11, 19, 10, 0), null)));
        mvc.perform(me(get("/api/collections/101")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owner").value(true))
                .andExpect(jsonPath("$.collection.name").value("Trips"))
                .andExpect(jsonPath("$.events[0].event.title").value("Jazz Night"))
                .andExpect(jsonPath("$.events[1].available").value(false))
                .andExpect(jsonPath("$.events[1].event").doesNotExist());
    }

    @Test
    void privateOrMissingCollectionOfSomeoneElseIsNotFound() throws Exception {
        when(collections.findViewable(ME, 555)).thenReturn(Optional.empty());
        mvc.perform(me(get("/api/collections/555")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("This collection could not be found."));
        verify(collections, never()).eventsIn(anyInt());
    }

    @Test
    void publicCollectionOfSomeoneElseIsReadOnly() throws Exception {
        when(collections.findViewable(ME, 200)).thenReturn(Optional.of(
                new CollectionRepository.Shared(new EventCollection(200, "Best concerts", false, false, 0), "Ada", false)));
        mvc.perform(me(get("/api/collections/200")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owner").value(false))
                .andExpect(jsonPath("$.ownerName").value("Ada"));
    }

    // ---------------------------------------------------------------- saving events

    @Test
    void bookmarkSavesToTheWishlistAndUnbookmarkRemoves() throws Exception {
        mvc.perform(withCsrf(put("/api/collections/wishlist/events/3"), null)).andExpect(status().isNoContent());
        verify(collections).addEvent(WISHLIST, 3);
        mvc.perform(withCsrf(delete("/api/collections/wishlist/events/3"), null)).andExpect(status().isNoContent());
        verify(collections).removeEvent(WISHLIST, 3);
    }

    @Test
    void onlyPublishedEventsCanBeSaved() throws Exception {
        when(collections.isSaveable(9)).thenReturn(false); // draft, rejected, cancelled or missing
        mvc.perform(withCsrf(put("/api/collections/wishlist/events/9"), null))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("This event could not be found."));
        mvc.perform(withCsrf(put("/api/collections/101/events/9"), null)).andExpect(status().isNotFound());
        verify(collections, never()).addEvent(anyInt(), anyInt());
    }

    @Test
    void saveToAndRemoveFromACustomCollection() throws Exception {
        mvc.perform(withCsrf(put("/api/collections/101/events/3"), null)).andExpect(status().isNoContent());
        verify(collections).addEvent(TRIPS, 3);
        mvc.perform(withCsrf(delete("/api/collections/101/events/3"), null)).andExpect(status().isNoContent());
        verify(collections).removeEvent(TRIPS, 3);
    }

    @Test
    void savedEventsListEveryCollectionAnEventIsIn() throws Exception {
        Map<Integer, List<Integer>> saved = new LinkedHashMap<>();
        saved.put(3, List.of(WISHLIST, TRIPS));
        saved.put(5, List.of(TRIPS));
        when(collections.savedEvents(ME)).thenReturn(saved);
        mvc.perform(me(get("/api/collections/saved-events")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].eventId").value(3))
                .andExpect(jsonPath("$[0].collectionIds[1]").value(TRIPS))
                .andExpect(jsonPath("$[1].eventId").value(5));
    }

    // ---------------------------------------------------------------- trending (F8)

    @Test
    void trendingReturnsTheRankedEvents() throws Exception {
        when(collections.trending(12)).thenReturn(List.of(new TrendingEvent(1, 4, summary())));
        mvc.perform(me(get("/api/events/trending")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rank").value(1))
                .andExpect(jsonPath("$[0].weeklySaves").value(4))
                .andExpect(jsonPath("$[0].event.title").value("Jazz Night"));
    }

    // ---------------------------------------------------------------- helpers

    private EventSummary summary() {
        return new EventSummary(3, "Jazz Night", "Music", "Gulshan", "Club Lawn",
                LocalDateTime.of(2026, 12, 20, 18, 0), LocalDateTime.of(2026, 12, 20, 22, 0),
                new BigDecimal("0.00"), null, true);
    }

    private MockHttpServletRequestBuilder me(MockHttpServletRequestBuilder request) {
        return request.sessionAttr("SPRING_SECURITY_CONTEXT",
                new SecurityContextImpl(UsernamePasswordAuthenticationToken.authenticated("me@example.com", "", List.of())));
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request, String json) throws Exception {
        var session = new MockHttpSession();
        var response = mvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk()).andReturn();
        JsonNode body = JsonMapper.builder().build().readTree(response.getResponse().getContentAsString());
        request = me(request.session(session).header(body.get("headerName").stringValue(), body.get("token").stringValue()));
        return json == null ? request : request.contentType("application/json").content(json);
    }
}
