package org.nmcpye.datarun.datatemplateelement.scannedcode;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The Application Identifiers a normalized code may hold, in AI order, each with its GS1 format and its associations,
 * as the GS1 Barcode Syntax Dictionary gives them. A rule naming an AI outside this table is left out: such an AI is
 * refused before any rule is read.
 *
 * <pre>
 * 00  N18,csum,gcppos2
 * 01  N14,csum,gcppos2              ex=255,37
 * 02  N14,csum,gcppos2              ex=01,03 req=37
 * 10  X..20                         req=01,02,03,8006,8026
 * 11  N6,yymmd0                     req=01,02,03,8006,8026   (13, 15, 16 the same)
 * 17  N6,yymmd0                     req=01,02,03,255,8006,8026
 * 21  X..20                         req=01,03,8006 ex=235
 * 30  N..8                          req=01,02
 * 37  N..8                          req=00+02,00+8026
 * </pre>
 *
 * <p>{@code gcppos2} is not checked: without GS1's prefix list it asks only that the company prefix be digits, which a
 * numeric AI already is.</p>
 */
public enum ApplicationIdentifier {
    SSCC("00", Format.NUMERIC, 18, 18, Lint.CHECK_DIGIT, List.of(), List.of()),
    GTIN("01", Format.NUMERIC, 14, 14, Lint.CHECK_DIGIT, List.of(), List.of("37")),
    CONTENT("02", Format.NUMERIC, 14, 14, Lint.CHECK_DIGIT, List.of("37"), List.of("01")),
    BATCH_LOT("10", Format.CSET82, 1, 20, Lint.NONE, List.of("01", "02"), List.of()),
    PROD_DATE("11", Format.NUMERIC, 6, 6, Lint.DATE, List.of("01", "02"), List.of()),
    PACK_DATE("13", Format.NUMERIC, 6, 6, Lint.DATE, List.of("01", "02"), List.of()),
    BEST_BEFORE("15", Format.NUMERIC, 6, 6, Lint.DATE, List.of("01", "02"), List.of()),
    SELL_BY("16", Format.NUMERIC, 6, 6, Lint.DATE, List.of("01", "02"), List.of()),
    USE_BY("17", Format.NUMERIC, 6, 6, Lint.DATE, List.of("01", "02"), List.of()),
    SERIAL("21", Format.CSET82, 1, 20, Lint.NONE, List.of("01"), List.of()),
    VAR_COUNT("30", Format.NUMERIC, 1, 8, Lint.NONE, List.of("01", "02"), List.of()),
    COUNT("37", Format.NUMERIC, 1, 8, Lint.NONE, List.of("00+02"), List.of());

    /** The characters an AI's data may hold. */
    enum Format {
        /** Digits only. */
        NUMERIC,
        /** GS1 AI encodable character set 82: digits, Latin letters and {@code !"%&'()*+,-./:;<=>?_}. */
        CSET82
    }

    /** The check an AI's data gets once its length and characters are right. */
    enum Lint {
        NONE,
        /** The last digit is the GS1 check digit of the others. */
        CHECK_DIGIT,
        /** YYMMDD, where day {@code 00} means the month's last day. */
        DATE
    }

    private final String ai;
    private final Format format;
    private final int minLength;
    private final int maxLength;
    private final Lint lint;
    private final List<String> requires;
    private final List<String> excludes;

    /**
     * @param requires the AIs one of which must come with this one, each written as GS1 writes it: {@code 00+02} is
     *                 two AIs that must both come; empty for none
     * @param excludes the AIs that may not come with this one
     */
    ApplicationIdentifier(String ai, Format format, int minLength, int maxLength, Lint lint, List<String> requires,
                          List<String> excludes) {
        this.ai = ai;
        this.format = format;
        this.minLength = minLength;
        this.maxLength = maxLength;
        this.lint = lint;
        this.requires = requires;
        this.excludes = excludes;
    }

    /** The AI as printed between brackets. */
    public String ai() {
        return ai;
    }

    Format format() {
        return format;
    }

    int minLength() {
        return minLength;
    }

    int maxLength() {
        return maxLength;
    }

    Lint lint() {
        return lint;
    }

    List<String> requires() {
        return requires;
    }

    List<String> excludes() {
        return excludes;
    }

    /** The AI of this number, or empty for one this table does not hold. */
    public static Optional<ApplicationIdentifier> of(String ai) {
        return Arrays.stream(values()).filter(known -> known.ai.equals(ai)).findFirst();
    }
}
