package org.nmcpye.datarun.datatemplateelement.scannedcode;

import jakarta.annotation.PostConstruct;
import org.nmcpye.datarun.config.activation.ActivationSwitches;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * Stops the server from starting when GS1's Syntax Engine cannot check codes: its native library does not load, or it
 * reads a known code wrongly ({@link Gs1SyntaxEngine#selfCheckFault}). Without it every upload holding a scanned code
 * would fail one by one; so the start fails instead, before the server takes traffic. A deploy replaces the container
 * ({@code release-boundary.md}, Release, step 4), so the previous one is gone by then: {@code restart: always} starts
 * the new one again and again, each start failing the same way, and the API stays down until the previous image is
 * restored (Rollback), or the scanned-code check is switched off.
 * <p>
 * It runs only while the check is on ({@link ScannedCodeCheckSwitch}): off, nothing loads the library.
 */
@Component
class Gs1SyntaxEngineStartupCheck {

    private static final Logger log = LoggerFactory.getLogger(Gs1SyntaxEngineStartupCheck.class);

    private final ActivationSwitches switches;
    private final Supplier<Optional<String>> selfCheck;

    @Autowired
    Gs1SyntaxEngineStartupCheck(ActivationSwitches switches) {
        this(switches, Gs1SyntaxEngine::selfCheckFault);
    }

    /** @param selfCheck the engine's reading of known codes, {@link Gs1SyntaxEngine#selfCheckFault} but in tests */
    Gs1SyntaxEngineStartupCheck(ActivationSwitches switches, Supplier<Optional<String>> selfCheck) {
        this.switches = switches;
        this.selfCheck = selfCheck;
    }

    @PostConstruct
    void engineReadsKnownCodes() {
        if (!switches.isOn(ScannedCodeCheckSwitch.SCANNED_CODE_CHECK)) {
            log.info("The scanned-code check is off: GS1's Syntax Engine is not loaded, and uploads keep scanned "
                + "values as sent");
            return;
        }
        selfCheck.get().ifPresent(fault -> {
            throw new IllegalStateException("GS1's Syntax Engine reads known codes wrongly: " + fault);
        });
        log.info("GS1's Syntax Engine 1.4.1 loaded and reads known codes as GS1 does");
    }
}
