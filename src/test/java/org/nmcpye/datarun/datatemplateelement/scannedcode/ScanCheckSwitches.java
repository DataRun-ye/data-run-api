package org.nmcpye.datarun.datatemplateelement.scannedcode;

import org.nmcpye.datarun.config.activation.ActivationSwitch;
import org.nmcpye.datarun.config.activation.ActivationSwitches;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.Map;

/**
 * Activation switches as the application reads them at startup, with the scanned-code check declared
 * ({@link ScannedCodeCheckSwitch}) and its setting given, or none; the host's environment and system properties are not
 * read.
 */
public final class ScanCheckSwitches {

    private static final String SETTING = "datarun.activation." + ScannedCodeCheckSwitch.SCANNED_CODE_CHECK.name();

    private ScanCheckSwitches() {
    }

    /** The check with no setting, as a host that never set {@code DATARUN_ACTIVATION_SCANNED_CODE_CHECK}. */
    public static ActivationSwitches notSet() {
        return of(Map.of());
    }

    /** The check set on or off. */
    public static ActivationSwitches set(boolean on) {
        return of(Map.of(SETTING, String.valueOf(on)));
    }

    private static ActivationSwitches of(Map<String, Object> settings) {
        DefaultListableBeanFactory declared = new DefaultListableBeanFactory();
        declared.registerSingleton("scannedCodeCheck", ScannedCodeCheckSwitch.SCANNED_CODE_CHECK);
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addFirst(new MapPropertySource("test", settings));
        return new ActivationSwitches(declared.getBeanProvider(ActivationSwitch.class), environment);
    }
}
