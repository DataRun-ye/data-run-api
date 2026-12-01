package org.nmcpye.datarun.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Properties specific to Data Run Api.
 * <p>
 * Properties are configured in the {@code application.yml} file.
 * See {@link tech.jhipster.config.JHipsterProperties} for a good example.
 */
@ConfigurationProperties(prefix = "application", ignoreUnknownFields = false)
public class ApplicationProperties {

    private final Liquibase liquibase = new Liquibase();

    private final Flush lastSeen = new Flush();

    private final Flush clientRouteUse = new Flush();

    // jhipster-needle-application-properties-property

    public Liquibase getLiquibase() {
        return liquibase;
    }

    /** {@code application.last-seen}: the account's last visit, buffered and flushed by {@code LastSeenService}. */
    public Flush getLastSeen() {
        return lastSeen;
    }

    /**
     * {@code application.client-route-use}: the client route use record, buffered and flushed by
     * {@code ClientRouteUseService}.
     */
    public Flush getClientRouteUse() {
        return clientRouteUse;
    }

    // jhipster-needle-application-properties-property-getter

    public static class Liquibase {

        private Boolean asyncStart = true;

        public Boolean getAsyncStart() {
            return asyncStart;
        }

        public void setAsyncStart(Boolean asyncStart) {
            this.asyncStart = asyncStart;
        }
    }
    /**
     * A buffer flushed on a schedule. Declared because this prefix refuses unknown settings: without it, setting the
     * interval would fail the application's start.
     */
    public static class Flush {

        /**
         * How often the buffer is written: milliseconds ({@code 120000}), a simple duration ({@code 2m}) or an ISO-8601
         * one ({@code PT2M}), which the scheduler also reads. Its {@code @Scheduled} placeholder repeats the default.
         */
        private Duration flushInterval = Duration.ofMinutes(2);

        public Duration getFlushInterval() {
            return flushInterval;
        }

        public void setFlushInterval(Duration flushInterval) {
            this.flushInterval = flushInterval;
        }
    }
    // jhipster-needle-application-properties-property-class
}
