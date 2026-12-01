package org.nmcpye.datarun.clientrouteuse;

import org.nmcpye.datarun.common.exceptions.FailureShape;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

/**
 * Deletes the client route use rows not seen for {@value #KEPT_DAYS} days, once a day at 04:30. The period must exceed
 * the longest cycle in which a client calls a route: a campaign can call some routes only once in two years (ITN ran
 * in December 2024 and goes live again in December 2026), and a row deleted between two campaigns would make a
 * contract still in use look unused. A row seen again after its deletion is
 * written anew, its first seen then.
 *
 * <p>Telemetry, like the flush: a purge that fails is one WARN line, and the next day's purge deletes what it left.
 * It runs in its own transaction, bounded by a statement and a lock timeout.</p>
 */
@Component
public class ClientRouteUseRetention {

    /** How long a row is kept after it was last seen. */
    static final int KEPT_DAYS = 800;

    static final String PURGE = "DELETE FROM telemetry.client_route_use WHERE last_seen < ?";

    private static final Logger log = LoggerFactory.getLogger(ClientRouteUseRetention.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public ClientRouteUseRetention(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Scheduled(cron = "0 30 4 * * ?")
    public void purgeOnSchedule() {
        purge(Instant.now());
    }

    /** Deletes the rows last seen more than {@value #KEPT_DAYS} days before {@code now}; how many, 0 if it failed. */
    public int purge(Instant now) {
        Instant cutoff = now.minus(Duration.ofDays(KEPT_DAYS));
        try {
            Integer deleted = transactions.execute(status -> {
                jdbc.execute("SET LOCAL statement_timeout = '60s'");
                jdbc.execute("SET LOCAL lock_timeout = '5s'");
                return jdbc.update(PURGE, cutoff.atOffset(ZoneOffset.UTC));
            });
            int count = deleted == null ? 0 : deleted;
            if (count > 0) {
                log.info("Client route use: deleted {} rows not seen for {} days", count, KEPT_DAYS);
            }
            return count;
        } catch (RuntimeException e) {
            log.warn("Client route use: the purge of rows not seen for {} days failed: {}", KEPT_DAYS,
                FailureShape.of(e));
            return 0;
        }
    }
}
