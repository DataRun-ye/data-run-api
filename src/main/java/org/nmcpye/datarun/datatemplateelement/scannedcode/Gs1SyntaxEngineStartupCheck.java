package org.nmcpye.datarun.datatemplateelement.scannedcode;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Stops the server from starting when GS1's Syntax Engine cannot check codes: its native library does not load, or it
 * reads a known code wrongly ({@link Gs1SyntaxEngine#selfCheckFault}). Without it every upload holding a scanned code
 * would fail one by one; so the start fails instead, before the server takes traffic. A deploy replaces the container
 * ({@code release-boundary.md}, Release, step 4), so the previous one is gone by then: {@code restart: always} starts
 * the new one again and again, each start failing the same way, and the API stays down until the previous image is
 * restored (Rollback).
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
