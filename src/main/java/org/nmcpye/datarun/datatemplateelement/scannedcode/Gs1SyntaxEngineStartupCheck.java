package org.nmcpye.datarun.datatemplateelement.scannedcode;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Stops the server from starting when GS1's Syntax Engine cannot check codes: its native library does not load, or it
 * reads three known codes wrongly ({@link Gs1SyntaxEngine#selfCheckFault}). Without it every upload holding a scanned
 * code would fail; so the deploy fails instead, before the server takes traffic, and the previous image stays.
 */
@Component
class Gs1SyntaxEngineStartupCheck {

    private static final Logger log = LoggerFactory.getLogger(Gs1SyntaxEngineStartupCheck.class);

    @PostConstruct
    void engineReadsKnownCodes() {
        Gs1SyntaxEngine.selfCheckFault().ifPresent(fault -> {
            throw new IllegalStateException("GS1's Syntax Engine reads known codes wrongly: " + fault);
        });
        log.info("GS1's Syntax Engine 1.4.1 loaded and reads known codes as GS1 does");
    }
}
