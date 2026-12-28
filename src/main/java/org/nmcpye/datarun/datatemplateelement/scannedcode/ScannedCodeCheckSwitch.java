package org.nmcpye.datarun.datatemplateelement.scannedcode;

import org.nmcpye.datarun.config.activation.ActivationSwitch;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The scanned-code check's activation switch, {@code scanned-code-check}, off by default
 * ({@code datarun.activation.scanned-code-check}, or {@code DATARUN_ACTIVATION_SCANNED_CODE_CHECK}).
 * <ul>
 *   <li>On: uploads check each new scanned code with GS1's Syntax Engine and refuse one its field does not accept
 *       (E4130, {@link ScannedCodeCheck}), and the server loads the engine's native library and reads known codes with
 *       it before it starts ({@link Gs1SyntaxEngineStartupCheck}).</li>
 *   <li>Off: no native code is loaded or run, and uploads keep scanned values as sent, as before the check existed.</li>
 * </ul>
 * Publishing checks a field's scan settings either way: that check needs no engine.
 * <p>
 * Apps before the scanned-code release store a camera's raw output, which the check refuses, so it goes on once the app
 * that stores normalized codes is out as a forced update. It is also the incident switch for the native path
 * ({@code docs/features/scanned-code/spec.md}, D10).
 */
@Configuration
public class ScannedCodeCheckSwitch {

    public static final ActivationSwitch SCANNED_CODE_CHECK = ActivationSwitch.of("scanned-code-check",
        "checks each new scanned code of an upload with GS1's Syntax Engine and refuses one its field does not accept "
            + "(E4130); loads the engine's native library and reads known codes with it at startup");

    @Bean
    ActivationSwitch scannedCodeCheckActivationSwitch() {
        return SCANNED_CODE_CHECK;
    }
}
