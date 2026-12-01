package org.nmcpye.datarun.config;

import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.clientrouteuse.ClientRouteUseService;
import org.nmcpye.datarun.jpa.user.service.LastSeenService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.format.annotation.DurationFormat;
import org.springframework.format.datetime.standard.DurationFormatterUtils;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Duration;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The two flush intervals can be set: the {@code application} prefix refuses unknown settings, so each is declared,
 * and what the binder takes the scheduler reads the same way from the same key.
 */
class ApplicationPropertiesTest {

    @Configuration
    @EnableConfigurationProperties(ApplicationProperties.class)
    static class Properties {
    }

    private final ApplicationContextRunner runner =
        new ApplicationContextRunner().withUserConfiguration(Properties.class);

    private void bindsAndSchedules(String key, String value, Duration expected,
                                   Function<ApplicationProperties, Duration> read) {
        runner.withPropertyValues(key + "=" + value).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(read.apply(context.getBean(ApplicationProperties.class))).as(value).isEqualTo(expected);
        });
        assertThat(DurationFormatterUtils.detectAndParse(value, DurationFormat.Unit.MILLIS))
            .as("the scheduler reads " + value).isEqualTo(expected);
    }

    @Test
    void theLastSeenFlushIntervalCanBeSet() {
        Function<ApplicationProperties, Duration> read = properties -> properties.getLastSeen().getFlushInterval();
        bindsAndSchedules("application.last-seen.flush-interval", "60000", Duration.ofMinutes(1), read);
        bindsAndSchedules("application.last-seen.flush-interval", "5m", Duration.ofMinutes(5), read);
        bindsAndSchedules("application.last-seen.flush-interval", "PT30S", Duration.ofSeconds(30), read);
    }

    @Test
    void theClientRouteUseFlushIntervalCanBeSet() {
        Function<ApplicationProperties, Duration> read =
            properties -> properties.getClientRouteUse().getFlushInterval();
        bindsAndSchedules("application.client-route-use.flush-interval", "60000", Duration.ofMinutes(1), read);
        bindsAndSchedules("application.client-route-use.flush-interval", "5m", Duration.ofMinutes(5), read);
    }

    /** What the declarations are for: an undeclared setting under the prefix fails the start. */
    @Test
    void anUndeclaredSettingFailsTheStart() {
        runner.withPropertyValues("application.client-route-use.no-such-setting=1")
            .run(context -> assertThat(context).hasFailed());
    }

    /** The schedules read the declared keys, and their placeholders' defaults are the declared defaults. */
    @Test
    void theSchedulesReadTheDeclaredKeysWithTheDeclaredDefaults() throws Exception {
        ApplicationProperties defaults = new ApplicationProperties();
        assertThat(LastSeenService.class.getMethod("flushBuffer").getAnnotation(Scheduled.class).fixedRateString())
            .isEqualTo("${application.last-seen.flush-interval:"
                + defaults.getLastSeen().getFlushInterval().toMillis() + "}");
        assertThat(ClientRouteUseService.class.getMethod("flush").getAnnotation(Scheduled.class).fixedRateString())
            .isEqualTo("${application.client-route-use.flush-interval:"
                + defaults.getClientRouteUse().getFlushInterval().toMillis() + "}");
    }
}
