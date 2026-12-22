package org.nmcpye.datarun.datatemplateprocessor;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The lowest {@code referenceVersion} that receives the Reference forms: 1 unless the deployment's environment sets
 * it, so nothing changes until go-live raises it; below 1 the start stops, since apps before 6.0.2 (version 0) cannot
 * open those forms.
 */
class ReferenceFormPropertiesTest {

    private static final String VARIABLE = "DATARUN_REFERENCE_MIN_REFERENCE_VERSION";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(Binding.class);

    @EnableConfigurationProperties(ReferenceFormProperties.class)
    static class Binding {
    }

    /** As the process environment: Spring Boot maps {@code DATARUN_X_Y} names only in the systemEnvironment source. */
    private static ApplicationContextInitializer<ConfigurableApplicationContext> environment(String value) {
        return context -> context.getEnvironment().getPropertySources().replace(
            StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
            new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                Map.of(VARIABLE, value)));
    }

    private static int minimum(ConfigurableApplicationContext context) {
        return context.getBean(ReferenceFormProperties.class).getMinReferenceVersion();
    }

    @Test
    void unsetItIsOne() {
        runner.run(context -> assertThat(minimum(context)).isEqualTo(1));
    }

    @Test
    void theDeploymentsEnvironmentRaisesIt() {
        runner.withInitializer(environment("2")).run(context -> assertThat(minimum(context)).isEqualTo(2));
    }

    /** The compose files pass it as {@code ${NAME:-}}: left out of the {@code .env}, it arrives empty. */
    @Test
    void anEmptyValueIsUnset() {
        runner.withInitializer(environment("")).run(context -> assertThat(minimum(context)).isEqualTo(1));
    }

    /** The start's error names the value and the variable it came from. */
    @Test
    void belowOneTheStartStops() {
        runner.withInitializer(environment("0")).run(context -> assertThat(context).getFailure()
            .hasStackTraceContaining("rejected value [0]")
            .hasStackTraceContaining("origin \"" + VARIABLE + "\""));
    }
}
