package org.nmcpye.datarun.clientrouteuse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.IntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** The purge against PostgreSQL, with the application's transaction manager: it deletes old rows and commits. */
@IntegrationTest
class ClientRouteUseRetentionIT {

    private static final String USER = "01CLIENTROUTERETENTION0001";
    private static final Instant NOW = Instant.parse("2026-11-30T04:30:00Z");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ClientRouteUseRetention retention;

    @BeforeEach
    void startWithoutThisUsersRows() {
        deleteRows();
    }

    @AfterEach
    void deleteRows() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
            jdbc.update("DELETE FROM telemetry.client_route_use WHERE user_id = ?", USER));
    }

    /** A row last seen {@code ago} before NOW, first seen 30 days earlier. */
    private void row(String routeFamily, Duration ago) {
        Instant lastSeen = NOW.minus(ago);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> jdbc.update("""
                INSERT INTO telemetry.client_route_use
                    (user_id, route_family, user_agent, first_seen, last_seen, request_count)
                VALUES (?, ?, '', ?, ?, 1)""", USER, routeFamily,
            lastSeen.minus(Duration.ofDays(30)).atOffset(ZoneOffset.UTC), lastSeen.atOffset(ZoneOffset.UTC)));
    }

    @Test
    void deletesOnlyTheRowsNotSeenFor800Days() {
        row("GET /api/v1/last-season #old", Duration.ofDays(801));
        row("GET /api/v1/this-season #kept", Duration.ofDays(799));

        assertThat(retention.purge(NOW)).isGreaterThanOrEqualTo(1);

        assertThat(jdbc.queryForList("SELECT route_family FROM telemetry.client_route_use WHERE user_id = ?",
            String.class, USER)).as("committed").containsExactly("GET /api/v1/this-season #kept");
    }
}
