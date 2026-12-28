package org.nmcpye.datarun.datatemplateelement.scannedcode;

import org.nmcpye.datarun.datatemplateelement.scannedcode.CodeProblem.Reason;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * A normalized code, read: its element strings in printed form, sorted by AI, as a scanned-code field stores them
 * ({@code docs/features/scanned-code/CONTEXT.md}), for example
 * {@code (01)06973325391877(10)YE522545(11)251200(21)032561AD7}. A {@code (} in an AI's data is written {@code \(}, as
 * GS1's bracketed syntax writes it.
 *
 * <p>{@link #read} checks the value with GS1's Barcode Syntax Engine ({@link Gs1SyntaxEngine}), the one the phone app
 * reads codes with, so both accept the same element strings: every AI of GS1's Syntax Dictionary, its data's length,
 * characters, check digits, dates and other rules, then the associations (AIs that may not come together, AIs that
 * need others). DataRun's own rule comes on top: the code is normalized, each AI once and in order. Each element
 * string is read in turn, its AI known, then in order, then its data, and the associations last. The field's own
 * settings are {@link ScannedCodeCheck}'s.</p>
 */
public final class NormalizedCode {

    private static final char GS = '\u001D';
    /** The longest data of any AI in GS1's dictionary; longer data is never sent to the engine. */
    private static final int MAX_AI_DATA = 90;
    /** The digits of the longest AI, as many as a message quotes of an AI number. */
    private static final int ECHOED_DIGITS = 4;

    /** The element strings by AI, in the code's order, which is sorted. */
    private final Map<String, String> elements;

    private NormalizedCode(Map<String, String> elements) {
        this.elements = Collections.unmodifiableMap(elements);
    }

    /** The code that {@code value} writes, or the first problem of its syntax or associations. */
    public record Reading(NormalizedCode code, CodeProblem problem) {

        static Reading refused(CodeProblem problem) {
            return new Reading(null, problem);
        }
    }

    /**
     * Reads {@code value} with an engine of its own, closed when the reading ends.
     *
     * @param value a non-empty value of a scanned-code field
     * @throws IllegalStateException when the engine's native library does not load
     */
    public static Reading read(String value) {
        if (value.startsWith("]") || value.indexOf(GS) >= 0) {
            return Reading.refused(new CodeProblem(Reason.RAW_SCAN, "it is the code as the camera read it, as app "
                + "versions before the scanned-code release send it: update the app, then scan it again"));
        }
        if (!value.startsWith("(")) {
            return Reading.refused(EngineRefusals.notElementStrings());
        }
        if (value.length() > Gs1SyntaxEngine.MAX_INPUT) {
            return Reading.refused(new CodeProblem(Reason.BAD_LENGTH,
                "the code is too long for one label: " + EngineRefusals.CHECK_IT));
        }
        try (Gs1SyntaxEngine engine = Gs1SyntaxEngine.open()) {
            return read(value, engine);
        }
    }

    private static Reading read(String value, Gs1SyntaxEngine engine) {
        Map<String, String> elements = new LinkedHashMap<>();
        String previous = null;
        int at = 0;
        while (at < value.length()) {
            int close = value.indexOf(')', at + 1);
            if (close < 0) {
                return Reading.refused(EngineRefusals.notElementStrings());
            }
            String ai = value.substring(at + 1, close);
            if (!CheckDigit.isDigits(ai)) {
                return Reading.refused(EngineRefusals.notElementStrings());
            }
            StringBuilder data = new StringBuilder();
            at = close + 1;
            while (at < value.length() && value.charAt(at) != '(') {
                if (value.charAt(at) == '\\' && at + 1 < value.length() && value.charAt(at + 1) == '(') {
                    at++;
                }
                data.append(value.charAt(at));
                at++;
            }
            // The engine reads the element alone, without the associations, which need the others. Data it cannot
            // be given (none, which it reads as no element, or more than any AI holds) is a wrong length; the AI is
            // still asked about, with a digit for data.
            boolean sendable = !data.isEmpty() && data.length() <= MAX_AI_DATA;
            Optional<CodeProblem> problem = problemOf(
                engine.readBracketed(printed(ai, sendable ? data.toString() : "0"), false));
            if (problem.filter(found -> found.reason() == Reason.UNKNOWN_AI).isPresent()) {
                return Reading.refused(problem.get());
            }
            if (previous != null && ai.compareTo(previous) <= 0) {
                return Reading.refused(ai.equals(previous)
                    ? new CodeProblem(Reason.REPEATED_AI, "it holds (%s) twice: %s".formatted(ai,
                    EngineRefusals.CHECK_IT))
                    : new CodeProblem(Reason.NOT_SORTED, ("(%s) comes after (%s): DataRun keeps a code with its AIs "
                    + "in order, as the app writes it from the scanned-code release on: update the app, then scan or "
                    + "type it again").formatted(ai, previous)));
            }
            if (!sendable) {
                return Reading.refused(new CodeProblem(Reason.BAD_LENGTH, "(%s) is %s: %s".formatted(ai,
                    data.isEmpty() ? "empty" : "too long", EngineRefusals.CHECK_IT)));
            }
            if (problem.isPresent()) {
                return Reading.refused(problem.get());
            }
            elements.put(ai, data.toString());
            previous = ai;
        }
        return problemOf(engine.readBracketed(value, true))
            .map(Reading::refused)
            .orElseGet(() -> new Reading(new NormalizedCode(elements), null));
    }

    /** The data of {@code ai}, by its number, in this code; empty when it holds none. */
    public Optional<String> data(String ai) {
        return Optional.ofNullable(elements.get(ai));
    }

    /**
     * What this code names: a logistic unit when it holds {@code (00)}; else a trade item when it holds {@code (01)}
     * and {@code (21)}; else empty, no single thing.
     */
    public Optional<CodeLevel> level() {
        if (elements.containsKey("00")) {
            return Optional.of(CodeLevel.LOGISTIC_UNIT);
        }
        if (elements.containsKey("01") && elements.containsKey("21")) {
            return Optional.of(CodeLevel.TRADE_ITEM);
        }
        return Optional.empty();
    }

    /** The product this code names, the GTIN of {@code (01)} or of {@code (02)}; empty for an SSCC alone. */
    public Optional<String> product() {
        return data("01").or(() -> data("02"));
    }

    /**
     * The AI number as a message quotes it: at most {@value #ECHOED_DIGITS} digits, as many as the longest AI has, then
     * an ellipsis, so a long run of digits sent in brackets is never echoed whole.
     */
    static String echoed(String number) {
        return number.length() <= ECHOED_DIGITS ? number : number.substring(0, ECHOED_DIGITS) + "…";
    }

    /** An element string as the bracketed syntax writes it, a {@code (} in the data as {@code \(}. */
    private static String printed(String ai, String data) {
        return "(" + ai + ")" + data.replace("(", "\\(");
    }

    private static Optional<CodeProblem> problemOf(Gs1SyntaxEngine.Result result) {
        return result instanceof Gs1SyntaxEngine.Refusal refusal
            ? Optional.of(EngineRefusals.problemOf(refusal))
            : Optional.empty();
    }
}
