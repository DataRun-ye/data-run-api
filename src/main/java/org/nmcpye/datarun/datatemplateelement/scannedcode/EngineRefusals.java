package org.nmcpye.datarun.datatemplateelement.scannedcode;

import org.nmcpye.datarun.datatemplateelement.scannedcode.CodeProblem.Reason;

import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The problem an engine refusal names ({@link Gs1SyntaxEngine.Refusal}), in the words a person holding the phone reads.
 * The engine gives no error code, only an English message: its {@code tr_EN.h}, and its linters' messages, built with
 * {@code GS1_LINTER_ERR_STR_EN}. So the reason is read from the message of the vendored release, 1.4.1; the reader's
 * tests and the shared vectors pin the messages DataRun meets. A linter message not known here is {@code BAD_VALUE},
 * and any other message {@code NOT_ELEMENT_STRINGS}: the code is refused all the same.
 */
final class EngineRefusals {

    static final String CHECK_IT = "scan it again, or check the code typed from its label";

    private static final String AI = "AI \\((\\d+)\\)";

    /** Each message the engine gives about element strings, and the problem it names; the groups are the AIs. */
    private static final List<Message> MESSAGES = List.of(
        new Message("^Unrecognised AI: (\\d*)", m -> unknownAi(m.group(1))),
        new Message("^No known AI is a prefix of: ", m -> unknownAi(null)),
        new Message("^" + AI + " data is empty$", m -> problem(Reason.BAD_LENGTH, "(%s) is empty", m.group(1))),
        new Message("^" + AI + " data has incorrect length$",
            m -> problem(Reason.BAD_LENGTH, "(%s) has the wrong length", m.group(1))),
        new Message("^" + AI + " value is too short$", m -> problem(Reason.BAD_LENGTH, "(%s) is too short", m.group(1))),
        new Message("^" + AI + " (?:value|data) is too long$",
            m -> problem(Reason.BAD_LENGTH, "(%s) is too long", m.group(1))),
        new Message("^" + AI + " contains illegal \\^ character$", m -> notAGs1Character(m.group(1))),
        new Message("^" + AI + ": (.*)$", m -> linterProblem(m.group(1), m.group(2))),
        new Message("^It is invalid to pair " + AI + " with " + AI + "$", m -> excluded(m.group(1), m.group(2))),
        new Message("^Required AIs for " + AI + " are not satisfied: (.*)$", m -> required(m.group(1), m.group(2))),
        new Message("^Serial component must be present for " + AI + " when used with AI \\(8030\\)$",
            m -> problem(Reason.REQUIRED_AI, "(%s) needs its serial part when the code holds (8030)", m.group(1))),
        new Message("^Multiple instances of " + AI + " have different values$",
            m -> problem(Reason.REPEATED_AI, "it holds (%s) twice", m.group(1))),
        new Message("^(?:Maximum data length is |Too many AIs)",
            m -> new CodeProblem(Reason.BAD_LENGTH, "the code is too long for one label: " + CHECK_IT)));

    private EngineRefusals() {
    }

    /** The problem the refusal names; {@code NOT_ELEMENT_STRINGS} for a message not known here. */
    static CodeProblem problemOf(Gs1SyntaxEngine.Refusal refusal) {
        for (Message message : MESSAGES) {
            Matcher match = message.pattern().matcher(refusal.message());
            if (match.find()) {
                return message.problem().apply(match);
            }
        }
        return notElementStrings();
    }

    static CodeProblem notElementStrings() {
        return new CodeProblem(Reason.NOT_ELEMENT_STRINGS, "it is not written as element strings, (AI) and data, "
            + "as printed under the barcode: scan it again, or type it as printed");
    }

    /** An AI the engine's dictionary does not hold; {@code number} null when the engine does not say which. */
    static CodeProblem unknownAi(String number) {
        String which = number == null ? "an AI" : "(%s), an AI".formatted(NormalizedCode.echoed(number));
        return new CodeProblem(Reason.UNKNOWN_AI, ("it holds %s that GS1's dictionary does not hold: if the label "
            + "prints it, tell your system administrator").formatted(which));
    }

    /**
     * The problem a linter's message names, for any AI: the character sets, the check digits and check characters,
     * dates and times, lengths; any other value an AI may not hold is {@code BAD_VALUE}.
     */
    private static CodeProblem linterProblem(String ai, String linter) {
        if (linter.startsWith("A non-digit character was found")) {
            return problem(Reason.BAD_CHARACTER, "(%s) may hold digits only", ai);
        }
        if (linter.contains(" character was found where ") || linter.contains("an invalid character")
            || linter.equals("The GS1 Company Prefix is invalid.")) {
            // "A non-CSET 82 character …", "The IBAN contains an invalid character."; without a list of company
            // prefixes, the prefix linters refuse only a prefix that is not digits.
            return notAGs1Character(ai);
        }
        if (linter.equals("The numeric check digit is incorrect.")) {
            return problem(Reason.CHECK_DIGIT, "the check digit of (%s) is wrong", ai);
        }
        if (linter.equals("The alphanumeric check-character pair are incorrect.")
            || linter.equals("The IBAN is invalid since the check characters are incorrect.")) {
            return problem(Reason.CHECK_DIGIT, "the check characters of (%s) are wrong", ai);
        }
        if (linter.startsWith("The date contains an illegal") || linter.startsWith("The time contains an illegal")) {
            return problem(Reason.BAD_DATE, "(%s) is not a valid date or time", ai);
        }
        if (linter.contains(" too short") || linter.contains("shorter than") || linter.contains("must be 10 digits")) {
            return problem(Reason.BAD_LENGTH, "(%s) is too short", ai);
        }
        if (linter.contains(" too long")) {
            return problem(Reason.BAD_LENGTH, "(%s) is too long", ai);
        }
        return problem(Reason.BAD_VALUE, "(%s) holds a value it may not hold", ai);
    }

    private static CodeProblem notAGs1Character(String ai) {
        return problem(Reason.BAD_CHARACTER, "(%s) holds a character it may not hold", ai);
    }

    private static CodeProblem excluded(String one, String other) {
        String first = one.compareTo(other) < 0 ? one : other;
        String second = first.equals(one) ? other : one;
        return new CodeProblem(Reason.EXCLUDED_AI, "(%s) and (%s) cannot come in one code: scan one label at a time"
            .formatted(first, second));
    }

    /** The dictionary's requirement, {@code ,} for or and {@code +} for and: {@code 01,02+37}. */
    private static CodeProblem required(String ai, String requirement) {
        String needs = Arrays.stream(requirement.split(","))
            .map(all -> Arrays.stream(all.split("\\+")).map(n -> "(" + n.strip() + ")")
                .collect(Collectors.joining(" and ")))
            .collect(Collectors.joining(" or "));
        return new CodeProblem(Reason.REQUIRED_AI, "(%s) comes only with %s: scan the whole label, or type all of it"
            .formatted(ai, needs));
    }

    private static CodeProblem problem(Reason reason, String what, String ai) {
        return new CodeProblem(reason, what.formatted(ai) + ": " + CHECK_IT);
    }

    private record Message(Pattern pattern, Function<Matcher, CodeProblem> problem) {
        Message(String pattern, Function<Matcher, CodeProblem> problem) {
            this(Pattern.compile(pattern), problem);
        }
    }
}
