package org.nmcpye.datarun.clientrouteuse;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The daily purge of the client route use rows not seen for 800 days. */
class ClientRouteUseRetentionTest {

    private static final Instant NOW = Instant.parse("2026-11-30T04:30:00Z");

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final ClientRouteUseRetention retention = new ClientRouteUseRetention(jdbc, transactions);

    private final Logger logger = (Logger) LoggerFactory.getLogger(ClientRouteUseRetention.class);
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

    @Test
    void deletesTheRowsLastSeenMoreThan800DaysAgoInsideItsTimeouts() {
        when(jdbc.update(eq(ClientRouteUseRetention.PURGE), any(Object[].class))).thenReturn(3);

        assertThat(retention.purge(NOW)).isEqualTo(3);

        InOrder order = inOrder(jdbc);
        order.verify(jdbc).execute("SET LOCAL statement_timeout = '60s'");
        order.verify(jdbc).execute("SET LOCAL lock_timeout = '5s'");
        order.verify(jdbc).update(ClientRouteUseRetention.PURGE,
            Instant.parse("2024-09-21T04:30:00Z").atOffset(ZoneOffset.UTC));
        verify(transactions).commit(any());
    }

    @Test
    void aFailedPurgeIsOneWarningWithoutItsMessageAndNoFailure() {
        when(jdbc.update(eq(ClientRouteUseRetention.PURGE), any(Object[].class)))
            .thenThrow(new QueryTimeoutException("canceling statement due to statement timeout"));

        assertThat(retention.purge(NOW)).isZero();

        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).startsWith(
                "Client route use: the purge of rows not seen for 800 days failed: QueryTimeoutException");
            assertThat(event.getThrowableProxy()).isNull();
        });
        verify(transactions).rollback(any());
    }

    @Test
    void anEmptyPurgeLogsNothing() {
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);

        assertThat(retention.purge(NOW)).isZero();

        assertThat(logs.list).isEmpty();
    }
}
