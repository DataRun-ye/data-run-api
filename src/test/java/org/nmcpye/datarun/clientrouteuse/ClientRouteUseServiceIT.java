package org.nmcpye.datarun.clientrouteuse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.nmcpye.datarun.IntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The flush's upsert against PostgreSQL migrated by Liquibase, with the application's own transaction manager and
 * pool, which does not auto-commit: what a flush writes is committed, and a later flush adds to each row.
 */
@IntegrationTest
class ClientRouteUseServiceIT {

    private static final String USER = "01CLIENTROUTEUSEIT00000001";
    private static final String DART = "Dart/3.5 (dart:io)";
    private static final String MY_DETAILS = "GET /api/v1/myDetails";
    private static final Instant T0 = Instant.parse("2026-11-27T08:00:00Z");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Value("${spring.datasource.url}")
    private String url;

    @Value("${spring.datasource.username}")
    private String username;

    @Value("${spring.datasource.password}")
    private String password;

    /** Its own buffer, so no request another test made is flushed with these. */
    private ClientRouteUseService service;

    @BeforeEach
    void freshRecorder() {
        service = new ClientRouteUseService(jdbc, transactionManager);
        deleteRows();
    }

    @AfterEach
    void deleteRows() {
        // The pool does not auto-commit: outside a transaction the delete would be rolled back.
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
            jdbc.update("DELETE FROM telemetry.client_route_use WHERE user_id = ?", USER));
    }

    private List<String> rows() {
        return jdbc.query("""
                SELECT route_family, user_agent, app_version, first_seen, last_seen, request_count
                FROM telemetry.client_route_use WHERE user_id = ? ORDER BY route_family, user_agent""",
            (rs, n) -> String.join(" | ", rs.getString("route_family"), rs.getString("user_agent"),
                String.valueOf(rs.getString("app_version")),
                rs.getObject("first_seen", OffsetDateTime.class).toInstant().toString(),
                rs.getObject("last_seen", OffsetDateTime.class).toInstant().toString(),
                String.valueOf(rs.getLong("request_count"))),
            USER);
    }

    @Test
    void eachFlushAddsItsCountsWidensTheWindowAndKeepsTheLatestAppVersionItKnows() {
        service.record(USER, MY_DETAILS, DART, "6.1.0+55", T0.plusSeconds(60));
        service.record(USER, MY_DETAILS, DART, null, T0.plusSeconds(120));
        service.record(USER, MY_DETAILS, "", null, T0.plusSeconds(60));
        service.flush();

        assertThat(rows()).as("committed by the first flush").containsExactly(
            MY_DETAILS + " |  | null | 2026-11-27T08:01:00Z | 2026-11-27T08:01:00Z | 1",
            MY_DETAILS + " | " + DART + " | 6.1.0+55 | 2026-11-27T08:01:00Z | 2026-11-27T08:02:00Z | 2");

        // An earlier request flushed late, a later one, neither with an app version; the tool's first one.
        service.record(USER, MY_DETAILS, DART, null, T0);
        service.record(USER, MY_DETAILS, DART, null, T0.plusSeconds(300));
        service.record(USER, MY_DETAILS, "", "6.1.2+60", T0.plusSeconds(300));
        service.flush();

        assertThat(rows()).containsExactly(
            MY_DETAILS + " |  | 6.1.2+60 | 2026-11-27T08:01:00Z | 2026-11-27T08:05:00Z | 2",
            MY_DETAILS + " | " + DART + " | 6.1.0+55 | 2026-11-27T08:00:00Z | 2026-11-27T08:05:00Z | 4");

        service.record(USER, MY_DETAILS, DART, "6.1.2+60", T0.plusSeconds(360));
        service.record(USER, "GET /api/v1/removedRoute (no route matched)", DART, "6.1.2+60", T0.plusSeconds(360));
        service.flush();

        assertThat(rows()).containsExactly(
            MY_DETAILS + " |  | 6.1.2+60 | 2026-11-27T08:01:00Z | 2026-11-27T08:05:00Z | 2",
            MY_DETAILS + " | " + DART + " | 6.1.2+60 | 2026-11-27T08:00:00Z | 2026-11-27T08:06:00Z | 5",
            "GET /api/v1/removedRoute (no route matched) | " + DART
                + " | 6.1.2+60 | 2026-11-27T08:06:00Z | 2026-11-27T08:06:00Z | 1");
    }

    @Test
    void theLongestValuesTheFilterShapesFitTheTable() {
        String family = "GET /api/v1/" + "r".repeat(ClientRouteUseService.ROUTE_FAMILY_LENGTH - 12);
        String agent = "é".repeat(ClientRouteUseService.USER_AGENT_LENGTH);
        service.record(USER, family, agent, "1".repeat(32), T0);
        service.flush();

        assertThat(rows()).singleElement().satisfies(row -> assertThat(row).startsWith(family + " | " + agent + " | "));
    }

    /**
     * A row another transaction holds: the flush gives up at its 5 s lock timeout instead of waiting, and drops its
     * batch; the row keeps what it had. The holder connects outside the test pool, which has one connection.
     */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void aFlushThatMeetsALockedRowGivesUpAtItsLockTimeout() throws Exception {
        service.record(USER, MY_DETAILS, DART, null, T0);
        service.flush();

        try (Connection holder = DriverManager.getConnection(url, username, password)) {
            holder.setAutoCommit(false);
            try (Statement statement = holder.createStatement()) {
                statement.execute("SELECT 1 FROM telemetry.client_route_use WHERE user_id = '" + USER + "' FOR UPDATE");
            }
            service.record(USER, MY_DETAILS, DART, null, T0.plusSeconds(60));
            long start = System.nanoTime();
            service.flush();
            Duration waited = Duration.ofNanos(System.nanoTime() - start);
            holder.rollback();

            assertThat(waited).isBetween(Duration.ofSeconds(4), Duration.ofSeconds(30));
        }
        assertThat(rows()).containsExactly(
            MY_DETAILS + " | " + DART + " | null | 2026-11-27T08:00:00Z | 2026-11-27T08:00:00Z | 1");
    }
}
