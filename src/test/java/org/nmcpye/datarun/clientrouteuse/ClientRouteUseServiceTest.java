package org.nmcpye.datarun.clientrouteuse;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The in-memory merge of the client route use record, and what one flush writes. */
class ClientRouteUseServiceTest {

    private static final String USER = "01CLIENTROUTEUSE0000000001";
    private static final String DART = "Dart/3.5 (dart:io)";
    private static final String MY_DETAILS = "GET /api/v1/myDetails";
    private static final Instant T0 = Instant.parse("2026-11-27T08:00:00Z");

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final ClientRouteUseService service = new ClientRouteUseService(jdbc, transactions);

    private final Logger logger = (Logger) LoggerFactory.getLogger(ClientRouteUseService.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void captureLogs() {
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        logger.detachAppender(logs);
        logs.stop();
    }

    /** Flushes and returns the rows of the one batch it wrote. */
    @SuppressWarnings("unchecked")
    private List<Object[]> flushedRows() {
        when(jdbc.batchUpdate(anyString(), anyList(), any(int[].class))).thenReturn(new int[]{1});
        service.flush();
        ArgumentCaptor<List<Object[]>> rows = ArgumentCaptor.forClass(List.class);
        verify(jdbc).batchUpdate(eq(ClientRouteUseService.UPSERT), rows.capture(), any(int[].class));
        return rows.getValue();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    @Test
    void mergesOneKeysRequestsIntoOneRowWithTheirCountTheirWindowAndTheLatestAppVersion() {
        service.record(USER, MY_DETAILS, DART, "6.1.0+55", T0.plusSeconds(60));
        service.record(USER, MY_DETAILS, DART, "6.1.2+60", T0.plusSeconds(120));
        service.record(USER, MY_DETAILS, DART, null, T0);

        List<Object[]> rows = flushedRows();

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsExactly(USER, MY_DETAILS, DART, "6.1.2+60", utc(T0), utc(T0.plusSeconds(120)),
            3L);
        verify(transactions).commit(any());
    }

    @Test
    void aFlushSetsItsStatementAndLockTimeoutsBeforeItsBatch() {
        service.record(USER, MY_DETAILS, DART, null, T0);

        flushedRows();

        InOrder order = inOrder(jdbc);
        order.verify(jdbc).execute("SET LOCAL statement_timeout = '30s'");
        order.verify(jdbc).execute("SET LOCAL lock_timeout = '5s'");
        order.verify(jdbc).batchUpdate(eq(ClientRouteUseService.UPSERT), anyList(), any(int[].class));
    }

    @Test
    void anAppVersionNeverSentStaysUnknownSoTheStoredOneIsKept() {
        service.record(USER, MY_DETAILS, DART, null, T0);
        service.record(USER, MY_DETAILS, DART, null, T0.plusSeconds(1));

        assertThat(flushedRows().get(0)[3]).isNull();
    }

    @Test
    void eachRouteFamilyAndEachUserAgentIsARowOfItsOwnAndAMissingUserAgentIsNone() {
        service.record(USER, MY_DETAILS, DART, null, T0);
        service.record(USER, MY_DETAILS, "", null, T0);
        service.record(USER, MY_DETAILS, null, null, T0);
        service.record(USER, "GET /api/v1/assignments/forms", DART, null, T0);
        service.record("01CLIENTROUTEUSE0000000002", MY_DETAILS, DART, null, T0);

        List<Object[]> rows = flushedRows();

        assertThat(rows).extracting(row -> row[0] + " | " + row[1] + " | " + row[2] + " | " + row[6])
            .as("in key order")
            .containsExactly(
                USER + " | GET /api/v1/assignments/forms | " + DART + " | 1",
                USER + " | " + MY_DETAILS + " |  | 2",
                USER + " | " + MY_DETAILS + " | " + DART + " | 1",
                "01CLIENTROUTEUSE0000000002 | " + MY_DETAILS + " | " + DART + " | 1");
    }

    @Test
    void recordsNothingWithoutAUserARouteFamilyOrATime() {
        service.record(null, MY_DETAILS, DART, null, T0);
        service.record(USER, null, DART, null, T0);
        service.record(USER, MY_DETAILS, DART, null, null);

        service.flush();

        verifyNoInteractions(jdbc, transactions);
    }

    @Test
    void aFlushEmptiesTheBufferSoTheNextWritesOnlyWhatCameAfter() {
        service.record(USER, MY_DETAILS, DART, null, T0);
        flushedRows();

        service.flush();

        verify(jdbc).batchUpdate(anyString(), anyList(), any(int[].class));
    }

    /** Telemetry: a failed flush never reaches the scheduler, is one WARN line without the database's message. */
    @Test
    void aFailedFlushIsOneWarningWithoutItsMessageAndItsBatchIsDropped() {
        when(jdbc.batchUpdate(anyString(), anyList(), any(int[].class)))
            .thenThrow(new DataAccessResourceFailureException("Batch entry 0 " + USER + " was aborted"));
        service.record(USER, MY_DETAILS, DART, null, T0);

        service.flush();

        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                .startsWith("Client route use: dropped a batch of 1 rows: DataAccessResourceFailureException")
                .doesNotContain(USER);
            assertThat(event.getThrowableProxy()).isNull();
        });
        verify(transactions).rollback(any());
        verify(transactions, never()).commit(any());

        service.flush();
        verify(jdbc).batchUpdate(anyString(), anyList(), any(int[].class));
    }

    /**
     * The stress probe's shape: requests from several threads while flushes run back to back. A flush walks the
     * buffer while it empties it, and can meet a key again that a request put back after its removal; each batch still
     * holds a key once, and every request is counted exactly once over all batches. The two keys share a bin of the
     * buffer, where a key put back is appended behind the other, so the walk meets it again often.
     */
    @Test
    @SuppressWarnings("unchecked")
    void noBatchHoldsAKeyTwiceAndEveryRequestCountsOnceWhileFlushesRun() throws Exception {
        List<List<Object[]>> batches = Collections.synchronizedList(new ArrayList<>());
        when(jdbc.batchUpdate(anyString(), anyList(), any(int[].class))).thenAnswer(call -> {
            batches.add(List.copyOf((List<Object[]>) call.getArgument(1)));
            return new int[0];
        });
        List<String> routes = twoRoutesInOneBin();
        int threads = 4;
        int requests = 20_000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> recorders = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            recorders.add(pool.submit(() -> {
                start.await();
                for (int i = 0; i < requests; i++) {
                    service.record(USER, routes.get(i % 2), DART, null, T0.plusSeconds(i));
                }
                return null;
            }));
        }
        start.countDown();
        while (recorders.stream().anyMatch(recorder -> !recorder.isDone())) {
            service.flush();
        }
        for (Future<?> recorder : recorders) {
            recorder.get();
        }
        pool.shutdown();
        service.flush();

        assertThat(batches).isNotEmpty().allSatisfy(batch -> assertThat(batch.stream()
            .map(row -> row[0] + " " + row[1] + " " + row[2]).toList()).doesNotHaveDuplicates());
        assertThat(batches.stream().flatMap(List::stream).mapToLong(row -> (Long) row[6]).sum())
            .isEqualTo((long) threads * requests);
    }

    /** Two route families whose keys fall in the same bin of a 16-bin ConcurrentHashMap, where two keys stay. */
    private static List<String> twoRoutesInOneBin() {
        java.util.Map<Integer, String> firstByBin = new java.util.HashMap<>();
        for (int i = 0; ; i++) {
            String route = "GET /api/v1/route" + i;
            int hash = new ClientRouteUseService.Key(USER, route, DART).hashCode();
            int bin = (hash ^ (hash >>> 16)) & 15;
            String first = firstByBin.putIfAbsent(bin, route);
            if (first != null) {
                return List.of(first, route);
            }
        }
    }

    /** A client that varies its user agent or path cannot grow the buffer without bound; known keys still count. */
    @Test
    void aFullBufferStillCountsItsKeysAndReportsTheRequestsItCouldNotRecord() {
        int perUser = ClientRouteUseService.MAX_NEW_KEYS_PER_USER;
        for (int i = 0; i < ClientRouteUseService.MAX_PENDING; i++) {
            service.record("user " + i / perUser, MY_DETAILS, "agent " + i, null, T0);
        }
        service.record("a new user", MY_DETAILS, "one agent too many", null, T0);
        service.record("a new user", MY_DETAILS, "one more", null, T0);
        service.record("user 0", MY_DETAILS, "agent 0", null, T0.plusSeconds(1));

        List<Object[]> rows = flushedRows();

        assertThat(rows).hasSize(ClientRouteUseService.MAX_PENDING);
        assertThat(rows).noneMatch(row -> row[2].equals("one agent too many") || row[2].equals("one more"));
        assertThat(rows).filteredOn(row -> row[2].equals("agent 0")).singleElement()
            .satisfies(row -> assertThat(row[6]).isEqualTo(2L));
        assertThat(logs.list).filteredOn(event -> event.getLevel() == Level.WARN)
            .extracting(ILoggingEvent::getFormattedMessage)
            .containsExactly("Client route use: requests not recorded since the last flush: 2 with the buffer full "
                + "(10000 keys), 0 past a user's 100 new keys; 0 exceptions swallowed by LastSeenFilter, each losing "
                + "a request's last visit or its route use");

        service.record("a new user", MY_DETAILS, "one agent too many", null, T0);
        service.flush();
        assertThat(logs.list).filteredOn(event -> event.getLevel() == Level.WARN)
            .as("after a flush the buffer takes new keys again").hasSize(1);
    }

    /**
     * One user's client that varies its user agent or path adds at most 100 keys between two flushes, so it cannot
     * crowd out the others; its keys already held still count, and after a flush it may add new ones again.
     */
    @Test
    void aUserAddsAtMost100NewKeysBetweenTwoFlushes() {
        int limit = ClientRouteUseService.MAX_NEW_KEYS_PER_USER;
        for (int i = 0; i <= limit + 4; i++) {
            service.record(USER, MY_DETAILS, "agent " + i, null, T0);
        }
        service.record(USER, MY_DETAILS, "agent 0", null, T0.plusSeconds(1));
        service.record("01CLIENTROUTEUSE0000000002", MY_DETAILS, DART, null, T0);

        List<Object[]> rows = flushedRows();

        assertThat(rows).filteredOn(row -> row[0].equals(USER)).hasSize(limit);
        assertThat(rows).filteredOn(row -> row[0].equals(USER) && row[2].equals("agent 0")).singleElement()
            .satisfies(row -> assertThat(row[6]).isEqualTo(2L));
        assertThat(rows).filteredOn(row -> row[0].equals("01CLIENTROUTEUSE0000000002")).hasSize(1);
        assertThat(logs.list).filteredOn(event -> event.getLevel() == Level.WARN)
            .extracting(ILoggingEvent::getFormattedMessage)
            .containsExactly("Client route use: requests not recorded since the last flush: 0 with the buffer full "
                + "(10000 keys), 5 past a user's 100 new keys; 0 exceptions swallowed by LastSeenFilter, each losing "
                + "a request's last visit or its route use");

        service.record(USER, MY_DETAILS, "agent 104", null, T0);
        service.flush();
        verify(jdbc, times(2)).batchUpdate(anyString(), anyList(), any(int[].class));
    }

    /** The filter's swallowed exceptions are counted and reported at the next flush, even one with nothing to write. */
    @Test
    void reportsTheExceptionsTheFilterSwallowedAtTheNextFlush() {
        service.countFilterFailure();
        service.countFilterFailure();

        service.flush();
        service.flush();

        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).endsWith("; 2 exceptions swallowed by LastSeenFilter, "
                + "each losing a request's last visit or its route use");
        });
        verifyNoInteractions(jdbc);
    }
}
