package org.nmcpye.datarun.datatemplateelement.scannedcode;

import java.util.Arrays;
import java.util.Optional;

/**
 * What kind of thing a scanned code names, the values of a field's {@code scan.accepts}
 * (docs/features/scanned-code/CONTEXT.md).
 */
public enum CodeLevel {
    /** A package made up for transport and storage (a bale), named by its SSCC, {@code (00)}. */
    LOGISTIC_UNIT,
    /** A thing bought and used as one (a net), named by its GTIN and serial, {@code (01)} with {@code (21)}. */
    TRADE_ITEM;

    /** The level of this name, or empty for a name that is none. */
    public static Optional<CodeLevel> named(String name) {
        return Arrays.stream(values()).filter(level -> level.name().equals(name)).findFirst();
    }
}
