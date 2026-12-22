package org.nmcpye.datarun.web.rest.v1.appsettings;

import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.web.rest.v1.appsettings.AppSettingsProperties.Home;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The settings come from the deployment's environment, as {@code .env} names them, and each is the app's own default
 * until it is set (m@release/6.1.3 lib/core/settings/app_settings.dart:30-37), so the route changes nothing on a phone
 * until someone sets a value. A value the app would not accept (lines 41-72) stops the start, naming the setting.
 * Mobile code is cited as {@code m@<ref> path:lines}: the data-run-mobile repository at that ref.
 */
class AppSettingsPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(Binding.class);

    @EnableConfigurationProperties(AppSettingsProperties.class)
    static class Binding {
    }

    /** As the process environment: Spring Boot maps {@code DATARUN_X_Y} names only in the systemEnvironment source. */
    private static ApplicationContextInitializer<ConfigurableApplicationContext> environment(Map<String, Object> values) {
        return context -> context.getEnvironment().getPropertySources().replace(
            StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
            new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, values));
    }

    @Test
    void unsetEachIsTheAppsOwnDefault() {
        runner.run(context -> {
            AppSettingsProperties settings = context.getBean(AppSettingsProperties.class);
            assertThat(settings.getMoveSplit()).isTrue();
            assertThat(settings.getStartConfirmation()).isTrue();
            assertThat(settings.getHome()).isEqualTo(Home.FORMS);
            assertThat(settings.getSyncIntervalHours()).isEqualTo(24);
            assertThat(settings.getShare()).isTrue();
            assertThat(settings.getBackgroundSync()).isTrue();
        });
    }

    @Test
    void theDeploymentsEnvironmentSetsEach() {
        runner.withInitializer(environment(Map.of(
                "DATARUN_APP_SETTINGS_MOVE_SPLIT", "false",
                "DATARUN_APP_SETTINGS_START_CONFIRMATION", "false",
                "DATARUN_APP_SETTINGS_HOME", "places",
                "DATARUN_APP_SETTINGS_SYNC_INTERVAL_HOURS", "48",
                "DATARUN_APP_SETTINGS_SHARE", "false",
                "DATARUN_APP_SETTINGS_BACKGROUND_SYNC", "false")))
            .run(context -> {
                AppSettingsProperties settings = context.getBean(AppSettingsProperties.class);
                assertThat(settings.getMoveSplit()).isFalse();
                assertThat(settings.getStartConfirmation()).isFalse();
                assertThat(settings.getHome()).isEqualTo(Home.PLACES);
                assertThat(settings.getSyncIntervalHours()).isEqualTo(48);
                assertThat(settings.getShare()).isFalse();
                assertThat(settings.getBackgroundSync()).isFalse();
            });
    }

    /** The compose files pass each setting as {@code ${NAME:-}}: a name the {@code .env} leaves out arrives empty. */
    @Test
    void anEmptyValueIsUnset() {
        runner.withInitializer(environment(Map.of(
                "DATARUN_APP_SETTINGS_MOVE_SPLIT", "",
                "DATARUN_APP_SETTINGS_START_CONFIRMATION", "",
                "DATARUN_APP_SETTINGS_HOME", "",
                "DATARUN_APP_SETTINGS_SYNC_INTERVAL_HOURS", "",
                "DATARUN_APP_SETTINGS_SHARE", "",
                "DATARUN_APP_SETTINGS_BACKGROUND_SYNC", "")))
            .run(context -> {
                assertThat(context).hasNotFailed();
                AppSettingsProperties settings = context.getBean(AppSettingsProperties.class);
                assertThat(settings.getMoveSplit()).isTrue();
                assertThat(settings.getStartConfirmation()).isTrue();
                assertThat(settings.getHome()).isEqualTo(Home.FORMS);
                assertThat(settings.getSyncIntervalHours()).isEqualTo(24);
                assertThat(settings.getShare()).isTrue();
                assertThat(settings.getBackgroundSync()).isTrue();
            });
    }

    @Test
    void aSyncIntervalOutsideOneTo720HoursStopsTheStart() {
        for (String hours : new String[]{"0", "721", "-1"}) {
            runner.withPropertyValues("datarun.app-settings.sync-interval-hours=" + hours)
                .run(context -> assertThat(context).getFailure()
                    .hasStackTraceContaining("datarun.app-settings.sync-interval-hours"));
        }
        for (String hours : new String[]{"1", "720"}) {
            runner.withPropertyValues("datarun.app-settings.sync-interval-hours=" + hours)
                .run(context -> assertThat(context.getBean(AppSettingsProperties.class).getSyncIntervalHours())
                    .isEqualTo(Integer.parseInt(hours)));
        }
    }

    @Test
    void aHomeOtherThanFormsOrPlacesStopsTheStart() {
        runner.withPropertyValues("datarun.app-settings.home=list")
            .run(context -> assertThat(context).getFailure()
                .hasStackTraceContaining("datarun.app-settings.home"));
    }

    @Test
    void aSwitchThatIsNotTrueOrFalseStopsTheStart() {
        runner.withPropertyValues("datarun.app-settings.move-split=maybe")
            .run(context -> assertThat(context).getFailure()
                .hasStackTraceContaining("datarun.app-settings.move-split"));
    }
}
