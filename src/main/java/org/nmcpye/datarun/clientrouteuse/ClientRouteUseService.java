package org.nmcpye.datarun.clientrouteuse;

import org.nmcpye.datarun.common.exceptions.FailureShape;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Types;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The client route use record, {@code telemetry.client_route_use}: for each user, each client signature (the
 * {@code User-Agent}) and each route family it calls, when it was first and last seen, how many requests, and the
 * latest {@code X-App-Version}. Engineering reads it with SQL ({@code scripts/ops/client-route-use.sql}) to learn which
 * installed client contracts are still called, and by which app releases, before one is retired behind a version
 * gate. A Flutter app's user agent carries its Dart SDK version, which maps to app releases; that mapping is a later
 * analysis.
 *
 * <p>{@code LastSeenFilter} records each authenticated request here, with values it has already shaped: the user's
 * id, never a login; a route family of at most {@value #ROUTE_FAMILY_LENGTH} characters that holds a route pattern and
 * the name of the handler method MVC called, never an id; a user agent of at most {@value #USER_AGENT_LENGTH}
 * characters, empty when the request sent none. Two handlers on one path are two route families, so a renamed handler
 * method starts a new row; the report groups by route pattern, so a pattern's handlers can be summed.</p>
 *
 * <p>A request pays only an in-memory merge. Every two minutes the buffer is flushed in one batch upsert, which sums
 * the counts, keeps the earliest first seen and the latest last seen, and keeps the stored app version when the batch
 * has none. It runs in its own transaction, which no autocommit pool would give it, bounded by a 30 s statement
 * timeout and a 5 s lock timeout, so a slow or locked table costs a scheduler thread seconds, not minutes.</p>
 *
 * <p>It is telemetry. Nothing here can fail a request. A flush that fails is logged at WARN and its batch is dropped,
 * never retried, and a restart loses what the buffer held. Between two flushes the buffer holds at most
 * {@value #MAX_PENDING} keys, and a user adds at most {@value #MAX_NEW_KEYS_PER_USER} new ones, so a client that
 * varies its user agent or its path can neither exhaust memory nor crowd out the others. A request beyond either
 * limit is not recorded; it is counted and reported at the next flush, while requests on keys already held still
 * count.</p>
 *
 * <p>Rows grow with the distinct (user, route family, user agent) seen: a user adds at most
 * {@value #MAX_NEW_KEYS_PER_USER} per flush window, and {@link ClientRouteUseRetention} deletes a row 400 days after
 * it was last seen. Nothing else bounds them: their number is not "tens of thousands at most", only usually so.</p>
 */
@Service
public class ClientRouteUseService {

    /** The longest route family the table holds. */
    public static final int ROUTE_FAMILY_LENGTH = 256;
    /** The longest user agent the table holds. */
    public static final int USER_AGENT_LENGTH = 256;
    /** The most keys the buffer holds between two flushes. */
    static final int MAX_PENDING = 10_000;
    /** The most keys one user adds to the buffer between two flushes. */
    static final int MAX_NEW_KEYS_PER_USER = 100;

    private static final Logger log = LoggerFactory.getLogger(ClientRouteUseService.class);

    static final String UPSERT = """
        INSERT INTO telemetry.client_route_use
            (user_id, route_family, user_agent, app_version, first_seen, last_seen, request_count)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (user_id, route_family, user_agent) DO UPDATE SET
            app_version = COALESCE(EXCLUDED.app_version, client_route_use.app_version),
            first_seen = LEAST(EXCLUDED.first_seen, client_route_use.first_seen),
            last_seen = GREATEST(EXCLUDED.last_seen, client_route_use.last_seen),
            request_count = client_route_use.request_count + EXCLUDED.request_count
        """;
    /** A flush's bounds, set in its own transaction: no scheduler thread waits on a slow or locked database. */
    static final String STATEMENT_TIMEOUT = "SET LOCAL statement_timeout = '30s'";
    static final String LOCK_TIMEOUT = "SET LOCAL lock_timeout = '5s'";
    private static final int[] UPSERT_TYPES = {Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR,
        Types.TIMESTAMP_WITH_TIMEZONE, Types.TIMESTAMP_WITH_TIMEZONE, Types.BIGINT};

    private static final Comparator<Key> KEY_ORDER = Comparator.comparing(Key::userId)
        .thenComparing(Key::routeFamily).thenComparing(Key::userAgent);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    private final Map<Key, Use> pending = new ConcurrentHashMap<>();
    /** The keys each user added since the last flush; a soft count, as two racing requests may both add one. */
    private final Map<String, Integer> newKeys = new ConcurrentHashMap<>();
    private final AtomicLong bufferFull = new AtomicLong();
    private final AtomicLong pastUserLimit = new AtomicLong();
    private final AtomicLong filterFailures = new AtomicLong();

    /**
     * The transaction manager is resolved at the first flush: the filter that records here is created with the
     * servlet context, ahead of the other beans, and resolving it then would start JPA early.
     */
    public ClientRouteUseService(JdbcTemplate jdbc, @Lazy PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /**
     * One request, in memory only. A null app version means the request did not send a well-formed one, so the
     * latest known is kept; a null user agent counts as none. Without a user id, a route family or a time, nothing is
     * recorded.
     */
    public void record(String userId, String routeFamily, String userAgent, String appVersion, Instant at) {
        if (userId == null || routeFamily == null || at == null) {
            return;
        }
        Key key = new Key(userId, routeFamily, userAgent == null ? "" : userAgent);
        Use use = new Use(at, at, 1, appVersion);
        if (pending.computeIfPresent(key, (held, recorded) -> recorded.merge(use)) != null) {
            return;
        }
        if (pending.size() >= MAX_PENDING) {
            bufferFull.incrementAndGet();
            return;
        }
        if (newKeys.merge(userId, 1, Integer::sum) > MAX_NEW_KEYS_PER_USER) {
            pastUserLimit.incrementAndGet();
            return;
        }
        pending.merge(key, use, Use::merge);
    }

    /**
     * An exception {@code LastSeenFilter} swallowed so that the request goes on: it lost that request's last visit or
     * its route use. Counted, and reported at the next flush.
     */
    public void countFilterFailure() {
        filterFailures.incrementAndGet();
    }

    /** Writes everything recorded since the last flush in one batch upsert, every 2 minutes by default. */
    @Scheduled(fixedRateString = "${application.client-route-use.flush-interval:120000}")
    public void flush() {
        newKeys.clear();
        reportNotRecorded();
        Map<Key, Use> drained = new HashMap<>();
        for (Key key : pending.keySet()) {
            Use use = pending.remove(key);
            if (use != null) {
                // The walk can meet a key again that a request put back after its removal: one row per key.
                drained.merge(key, use, Use::merge);
            }
        }
        if (drained.isEmpty()) {
            return;
        }
        // One order for every batch, so two flushes never lock the same rows in opposite orders.
        List<Object[]> rows = drained.entrySet().stream().sorted(Map.Entry.comparingByKey(KEY_ORDER))
            .map(ClientRouteUseService::row).toList();
        try {
            transactions.executeWithoutResult(status -> {
                jdbc.execute(STATEMENT_TIMEOUT);
                jdbc.execute(LOCK_TIMEOUT);
                jdbc.batchUpdate(UPSERT, rows, UPSERT_TYPES);
            });
            log.debug("Client route use: flushed {} rows", rows.size());
        } catch (RuntimeException e) {
            log.warn("Client route use: dropped a batch of {} rows: {}", rows.size(), FailureShape.of(e));
        }
    }

    /** One WARN line when requests since the last flush were not recorded, with how many and why. */
    private void reportNotRecorded() {
        long full = bufferFull.getAndSet(0);
        long pastLimit = pastUserLimit.getAndSet(0);
        long failed = filterFailures.getAndSet(0);
        if (full + pastLimit + failed > 0) {
            log.warn("Client route use: requests not recorded since the last flush: {} with the buffer full ({} keys), "
                + "{} past a user's {} new keys; {} exceptions swallowed by LastSeenFilter, each losing a request's "
                + "last visit or its route use", full, MAX_PENDING, pastLimit, MAX_NEW_KEYS_PER_USER, failed);
        }
    }

    private static Object[] row(Map.Entry<Key, Use> entry) {
        Key key = entry.getKey();
        Use use = entry.getValue();
        return new Object[]{key.userId(), key.routeFamily(), key.userAgent(), use.appVersion(),
            use.firstSeen().atOffset(ZoneOffset.UTC), use.lastSeen().atOffset(ZoneOffset.UTC), use.count()};
    }

    /** Package-private so that a test can place two keys in one bin of the buffer. */
    record Key(String userId, String routeFamily, String userAgent) {
    }

    /** What the requests of one key said since the last flush; the app version is the latest one sent. */
    private record Use(Instant firstSeen, Instant lastSeen, long count, String appVersion) {

        Use merge(Use newer) {
            return new Use(
                newer.firstSeen().isBefore(firstSeen) ? newer.firstSeen() : firstSeen,
                newer.lastSeen().isAfter(lastSeen) ? newer.lastSeen() : lastSeen,
                count + newer.count(),
                newer.appVersion() != null ? newer.appVersion() : appVersion);
        }
    }
}
