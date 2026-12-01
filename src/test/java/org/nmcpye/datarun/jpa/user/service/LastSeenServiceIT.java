package org.nmcpye.datarun.jpa.user.service;

import org.junit.jupiter.api.AfterEach;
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
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The last-seen flush through its transactional bean, against PostgreSQL: its lock timeout holds inside its own
 * transaction, so a row another transaction holds makes it give up after 5 s, with no failure out of the flush.
 */
@IntegrationTest
class LastSeenServiceIT {

    private static final String USER = "01LASTSEENLOCKTIMEOUT00001";
    private static final Instant T0 = Instant.parse("2026-11-30T08:00:00Z");

    @Autowired
    private LastSeenService lastSeen;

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

    @AfterEach
    void deleteTheRow() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
            jdbc.update("DELETE FROM user_last_seen WHERE user_id = ?", USER));
    }

    private Timestamp lastSeenOf() {
        return jdbc.queryForObject("SELECT last_seen FROM user_last_seen WHERE user_id = ?", Timestamp.class, USER);
    }

    /** The holder connects outside the test pool, which has one connection. */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void aFlushThatMeetsALockedRowGivesUpAtItsLockTimeout() throws Exception {
        lastSeen.touch(USER, T0);
        lastSeen.flushBuffer();
        assertThat(lastSeenOf()).isEqualTo(Timestamp.from(T0));

        try (Connection holder = DriverManager.getConnection(url, username, password)) {
            holder.setAutoCommit(false);
            try (Statement statement = holder.createStatement()) {
                statement.execute("SELECT 1 FROM user_last_seen WHERE user_id = '" + USER + "' FOR UPDATE");
            }
            lastSeen.touch(USER, T0.plusSeconds(60));
            long start = System.nanoTime();
            lastSeen.flushBuffer();
            Duration waited = Duration.ofNanos(System.nanoTime() - start);
            holder.rollback();

            assertThat(waited).isBetween(Duration.ofSeconds(4), Duration.ofSeconds(20));
        }
        assertThat(lastSeenOf()).as("the dropped batch changed nothing").isEqualTo(Timestamp.from(T0));
    }
}
