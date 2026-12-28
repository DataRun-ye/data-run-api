package org.nmcpye.datarun.datatemplateelement.scannedcode;

import org.nmcpye.datarun.datatemplateelement.scannedcode.ApplicationIdentifier.Format;
import org.nmcpye.datarun.datatemplateelement.scannedcode.CodeProblem.Reason;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * A normalized code, read: its element strings in printed form, sorted by AI, as a scanned-code field stores them
 * ({@code docs/features/scanned-code/CONTEXT.md}), for example
 * {@code (01)06973325391877(10)YE522545(11)251200(21)032561AD7}. A {@code (} in an AI's data is written {@code \(}, as
 * GS1's bracketed syntax writes it.
 *
 * <p>{@link #read} checks, in GS1's order, the syntax (each AI known, sorted and once; its data's length, characters,
 * check digit and date) and then the associations (AIs that may not come together, AIs that need others). The field's
 * own settings are {@link ScannedCodeCheck}'s.</p>
 */
public final class NormalizedCode {

    private static final char GS = '\u001D';
    private static final String CSET82 =
        "!\"%&'()*+,-./0123456789:;<=>?ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz";
    private static final String CHECK_IT = "scan it again, or check the code typed from its label";
    /** The digits of the longest AI, as many as a message quotes of an AI number. */
    private static final int ECHOED_DIGITS = 4;

    private final Map<ApplicationIdentifier, String> elements;

    private NormalizedCode(Map<ApplicationIdentifier, String> elements) {
        this.elements = Collections.unmodifiableMap(elements);
    }

    /** The code that {@code value} writes, or the first problem of its syntax or associations. */
    public record Reading(NormalizedCode code, CodeProblem problem) {

        static Reading refused(Reason reason, String message) {
            return new Reading(null, new CodeProblem(reason, message));
        }
    }

    /**
     * Reads {@code value}.
     *
     * @param value a non-empty value of a scanned-code field
     */
    public static Reading read(String value) {
        if (value.startsWith("]") || value.indexOf(GS) >= 0) {
            return Reading.refused(Reason.RAW_SCAN, "it is the code as the camera read it, as app versions before "
                + "the scanned-code release send it: update the app, then scan it again");
        }
        if (!value.startsWith("(")) {
            return notElementStrings();
        }
        Map<ApplicationIdentifier, String> elements = new EnumMap<>(ApplicationIdentifier.class);
        ApplicationIdentifier previous = null;
        int at = 0;
        while (at < value.length()) {
            int close = value.indexOf(')', at + 1);
            if (close < 0) {
                return notElementStrings();
            }
            String number = value.substring(at + 1, close);
            if (!CheckDigit.isDigits(number)) {
                return notElementStrings();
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
            Optional<ApplicationIdentifier> known = ApplicationIdentifier.of(number);
            if (known.isEmpty()) {
                return Reading.refused(Reason.UNKNOWN_AI, ("it holds (%s), an AI DataRun does not read: if the label "
                    + "prints it, tell your system administrator").formatted(echoed(number)));
            }
            ApplicationIdentifier ai = known.get();
            if (previous != null && ai.compareTo(previous) <= 0) {
                return ai == previous
                    ? Reading.refused(Reason.REPEATED_AI, "it holds (%s) twice: %s".formatted(ai.ai(), CHECK_IT))
                    : Reading.refused(Reason.NOT_SORTED, ("(%s) comes after (%s): DataRun keeps a code with its AIs "
                    + "in order, as the app writes it from the scanned-code release on: update the app, then scan or "
                    + "type it again").formatted(ai.ai(), previous.ai()));
            }
            Optional<CodeProblem> problem = dataProblem(ai, data.toString());
            if (problem.isPresent()) {
                return new Reading(null, problem.get());
            }
            elements.put(ai, data.toString());
            previous = ai;
        }
        return associationProblem(elements)
            .map(problem -> new Reading(null, problem))
            .orElseGet(() -> new Reading(new NormalizedCode(elements), null));
    }

    /** The data of {@code ai} in this code, or empty when it holds none. */
    public Optional<String> data(ApplicationIdentifier ai) {
        return Optional.ofNullable(elements.get(ai));
    }

    /**
     * What this code names: a logistic unit when it holds {@code (00)}; else a trade item when it holds {@code (01)}
     * and {@code (21)}; else empty, no single thing.
     */
    public Optional<CodeLevel> level() {
        if (elements.containsKey(ApplicationIdentifier.SSCC)) {
            return Optional.of(CodeLevel.LOGISTIC_UNIT);
        }
        if (elements.containsKey(ApplicationIdentifier.GTIN) && elements.containsKey(ApplicationIdentifier.SERIAL)) {
            return Optional.of(CodeLevel.TRADE_ITEM);
        }
        return Optional.empty();
    }

    /** The product this code names, the GTIN of {@code (01)} or of {@code (02)}; empty for an SSCC alone. */
    public Optional<String> product() {
        return data(ApplicationIdentifier.GTIN).or(() -> data(ApplicationIdentifier.CONTENT));
    }

    /**
     * The AI number as a message quotes it: at most {@value #ECHOED_DIGITS} digits, as many as the longest AI has, then
     * an ellipsis, so a long run of digits sent in brackets is never echoed whole.
     */
    static String echoed(String number) {
        return number.length() <= ECHOED_DIGITS ? number : number.substring(0, ECHOED_DIGITS) + "…";
    }

    private static Reading notElementStrings() {
        return Reading.refused(Reason.NOT_ELEMENT_STRINGS, "it is not written as element strings, (AI) and data, "
            + "as printed under the barcode: scan it again, or type it as printed");
    }

    private static Optional<CodeProblem> dataProblem(ApplicationIdentifier ai, String data) {
        boolean numeric = ai.format() == Format.NUMERIC;
        if (data.length() < ai.minLength() || data.length() > ai.maxLength()) {
            String length = ai.minLength() == ai.maxLength() ? String.valueOf(ai.minLength())
                : ai.minLength() + " to " + ai.maxLength();
            return problem(Reason.BAD_LENGTH, "(%s) must have %s %s: %s"
                .formatted(ai.ai(), length, numeric ? "digits" : "characters", CHECK_IT));
        }
        if (numeric ? !CheckDigit.isDigits(data) : !data.chars().allMatch(c -> CSET82.indexOf(c) >= 0)) {
            return problem(Reason.BAD_CHARACTER, (numeric ? "(%s) may hold digits only: %s"
                : "(%s) holds a character no GS1 code holds: %s").formatted(ai.ai(), CHECK_IT));
        }
        return switch (ai.lint()) {
            case CHECK_DIGIT -> CheckDigit.holds(data) ? Optional.empty()
                : problem(Reason.CHECK_DIGIT, "the check digit of (%s) is wrong: %s".formatted(ai.ai(), CHECK_IT));
            case DATE -> isDate(data) ? Optional.empty()
                : problem(Reason.BAD_DATE, "(%s) is not a date written YYMMDD: %s".formatted(ai.ai(), CHECK_IT));
            case NONE -> Optional.empty();
        };
    }

    /**
     * Whether six digits are a date YYMMDD, day {@code 00} allowed for the month's last day. February has 29 days in a
     * year YY divisible by 4: GS1 places YY within 49 years before and 50 after today, so YY {@code 00} is 2000 until
     * 2050, and 2000 had a 29th.
     */
    private static boolean isDate(String digits) {
        int year = Integer.parseInt(digits.substring(0, 2));
        int month = Integer.parseInt(digits.substring(2, 4));
        int day = Integer.parseInt(digits.substring(4, 6));
        if (month < 1 || month > 12) {
            return false;
        }
        int days = switch (month) {
            case 2 -> year % 4 == 0 ? 29 : 28;
            case 4, 6, 9, 11 -> 30;
            default -> 31;
        };
        return day <= days;
    }

    private static Optional<CodeProblem> associationProblem(Map<ApplicationIdentifier, String> elements) {
        for (ApplicationIdentifier ai : elements.keySet()) {
            for (String excluded : ai.excludes()) {
                Optional<ApplicationIdentifier> other = ApplicationIdentifier.of(excluded);
                if (other.isPresent() && elements.containsKey(other.get())) {
                    ApplicationIdentifier first = ai.compareTo(other.get()) < 0 ? ai : other.get();
                    ApplicationIdentifier second = first == ai ? other.get() : ai;
                    return problem(Reason.EXCLUDED_AI, ("(%s) and (%s) cannot come in one code: scan one label at "
                        + "a time").formatted(first.ai(), second.ai()));
                }
            }
        }
        for (ApplicationIdentifier ai : elements.keySet()) {
            if (!ai.requires().isEmpty() && ai.requires().stream().noneMatch(all -> holdsAll(elements, all))) {
                String needs = ai.requires().stream()
                    .map(all -> Arrays.stream(all.split("\\+")).map(n -> "(" + n + ")")
                        .collect(Collectors.joining(" and ")))
                    .collect(Collectors.joining(" or "));
                return problem(Reason.REQUIRED_AI, "(%s) comes only with %s: scan the whole label, or type all of it"
                    .formatted(ai.ai(), needs));
            }
        }
        return Optional.empty();
    }

    private static boolean holdsAll(Map<ApplicationIdentifier, String> elements, String all) {
        for (String number : all.split("\\+")) {
            Optional<ApplicationIdentifier> ai = ApplicationIdentifier.of(number);
            if (ai.isEmpty() || !elements.containsKey(ai.get())) {
                return false;
            }
        }
        return true;
    }

    private static Optional<CodeProblem> problem(Reason reason, String message) {
        return Optional.of(new CodeProblem(reason, message));
    }
}
