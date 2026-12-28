package org.nmcpye.datarun.datatemplateelement.scannedcode;

/**
 * Why a value is not a code its field accepts: the first problem found, checks in GS1's order (syntax and check
 * digits, then associations, then the field's own settings).
 *
 * @param reason  the stable name of the problem, as the shared test vectors give it
 *                ({@code docs/features/scanned-code/test-vectors.json})
 * @param message what is wrong and what to do, in plain words, for the person holding the phone
 */
public record CodeProblem(Reason reason, String message) {

    /** The problems, in the order they are looked for. */
    public enum Reason {
        /** The value is not text. */
        NOT_TEXT,
        /** The value is a reader's output: a symbology identifier ({@code ]C1}, {@code ]d2}) or a GS character. */
        RAW_SCAN,
        /** The value is not element strings in brackets, {@code (AI)data}. */
        NOT_ELEMENT_STRINGS,
        /** An AI that GS1's Syntax Dictionary, as the engine embeds it, does not hold. */
        UNKNOWN_AI,
        /** An AI comes after a higher one: the value is not normalized. */
        NOT_SORTED,
        /** An AI comes twice. */
        REPEATED_AI,
        /** An AI's data is too short or too long. */
        BAD_LENGTH,
        /** An AI's data holds a character its format does not allow. */
        BAD_CHARACTER,
        /** An AI's check digit or check characters are wrong, such as the last digit of a GTIN or an SSCC. */
        CHECK_DIGIT,
        /** An AI's date or time is not one, such as month 13; a date YYMMDD may have day 00. */
        BAD_DATE,
        /** An AI's data breaks another rule of GS1's dictionary for it, such as a country code that is none. */
        BAD_VALUE,
        /** Two AIs that may not come together, such as {@code (01)} and {@code (37)}. */
        EXCLUDED_AI,
        /** An AI without the AIs it needs, such as {@code (37)} without {@code (00)} and {@code (02)}. */
        REQUIRED_AI,
        /** A well-formed code that names no single thing: neither {@code (00)}, nor {@code (01)} with {@code (21)}. */
        NO_INSTANCE,
        /** The code names a level the field does not accept ({@code scan.accepts}). */
        LEVEL_NOT_ACCEPTED,
        /** The code's product is not one of the field's GTINs ({@code scan.gtins}). */
        PRODUCT_NOT_ACCEPTED
    }
}
