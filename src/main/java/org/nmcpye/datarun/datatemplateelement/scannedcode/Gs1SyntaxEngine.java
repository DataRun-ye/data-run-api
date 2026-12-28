package org.nmcpye.datarun.datatemplateelement.scannedcode;

import org.gs1.gs1encoders.GS1Encoder;
import org.gs1.gs1encoders.GS1EncoderGeneralException;
import org.gs1.gs1encoders.GS1EncoderParameterException;
import org.nmcpye.datarun.datatemplateelement.scannedcode.CodeProblem.Reason;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One instance of GS1's Barcode Syntax Engine, release 1.4.1, through its own Java binding
 * ({@code third_party/gs1-syntax-engine}): the same engine and AI table the phone app reads codes with, so both accept
 * exactly the same element strings. The engine is C, loaded through JNI: a fault in it would stop the whole server,
 * not one upload. So its use keeps to the rules its native code needs:
 * <ul>
 *   <li>an instance belongs to one check on one thread, and is closed when the check ends: the engine keeps its
 *       options, its result and its error in the instance, and is safe only when no two threads share one;</li>
 *   <li>every option is set on every call, since an instance keeps them;</li>
 *   <li>after a refusal its message is read from the binding's exception, before any other call clears it;</li>
 *   <li>the input is never null, never longer than the engine's own limit ({@value #MAX_INPUT} characters), and
 *       printable ASCII only: a character the engine would misread ({@link #forEngine}) becomes {@code ^}, which the
 *       engine refuses in every AI's data, so it refuses the code at that AI, and what it echoes back is ASCII
 *       too;</li>
 *   <li>no call follows {@link #close}.</li>
 * </ul>
 * The engine runs with its embedded AI table, GS1 Syntax Dictionary release 2026-01-27; unknown AIs are refused.
 */
final class Gs1SyntaxEngine implements AutoCloseable {

    /** The longest input the engine reads, its {@code MAX_DATA}. */
    static final int MAX_INPUT = 8191;

    /** What {@link #forEngine} gives the engine for a character it would misread. */
    static final char MISREAD = '^';

    /** What the engine read, or why it refused the input. */
    sealed interface Result permits Elements, Refusal {
    }

    /** The element strings the engine read, in the input's order. */
    record Elements(List<Element> elements) implements Result {
    }

    /** One element string: its AI and its data. */
    record Element(String ai, String data) {
    }

    /** The engine's refusal, by its message. */
    record Refusal(String message) implements Result {
    }

    private final GS1Encoder encoder;
    private boolean closed;

    private Gs1SyntaxEngine(GS1Encoder encoder) {
        this.encoder = encoder;
    }

    /**
     * Starts an engine with its embedded AI table.
     *
     * @throws IllegalStateException when the native library does not load or the engine does not start
     */
    static Gs1SyntaxEngine open() {
        try {
            return new Gs1SyntaxEngine(new GS1Encoder());
        } catch (GS1EncoderGeneralException | LinkageError failure) {
            throw new IllegalStateException("GS1's Syntax Engine did not start (its native library is "
                + "libgs1encoders.so, found through java.library.path): " + failure, failure);
        }
    }

    /**
     * Reads element strings in brackets, {@code (01)…(21)…}, a {@code (} in data written {@code \(}.
     *
     * @param requisites whether AIs that need others are checked; AIs that may not come together always are
     */
    Result readBracketed(String aiData, boolean requisites) {
        if (closed) {
            throw new IllegalStateException("This engine is closed");
        }
        String input = forEngine(Objects.requireNonNull(aiData));
        if (input.length() > MAX_INPUT) {
            return new Refusal("Maximum data length is " + MAX_INPUT + " characters");
        }
        try {
            encoder.setPermitUnknownAIs(false);
            encoder.setPermitZeroSuppressedGTINinDLuris(false);
            encoder.setIncludeDataTitlesInHRI(false);
            encoder.setValidationEnabled(GS1Encoder.Validation.RequisiteAIs, requisites);
            encoder.setValidationEnabled(GS1Encoder.Validation.UnknownAInotDLattr, true);
            encoder.setAIdataStr(input);
        } catch (GS1EncoderParameterException refused) {
            return new Refusal(Objects.toString(refused.getMessage(), ""));
        }
        List<Element> elements = new ArrayList<>();
        for (String line : encoder.getHRI()) {
            Optional<Element> element = element(line);
            if (element.isEmpty()) {
                return new Refusal("Unexpected HRI: " + line);
            }
            elements.add(element.get());
        }
        return new Elements(List.copyOf(elements));
    }

    @Override
    public void close() {
        if (!closed) {
            closed = true;
            encoder.close();
        }
    }

    /**
     * Whether the engine reads known codes as GS1 does, on one engine in turn: a net and a bale's SSCC are read; an
     * SSCC with a wrong check digit is refused for it; a count alone is refused for the AIs it requires when
     * requisites are checked, and read when they are not, so the option is set on every call. Refusals are judged by
     * the problem DataRun names them ({@link EngineRefusals}). Empty when it does, else what it read. A library that
     * loads but reads wrongly is no engine to check codes with.
     */
    static Optional<String> selfCheckFault() {
        try (Gs1SyntaxEngine engine = open()) {
            return read(engine.readBracketed("(01)06973325391877(21)A1", true), "a net",
                new Element("01", "06973325391877"), new Element("21", "A1"))
                .or(() -> read(engine.readBracketed("(00)069733253918768274", true), "a bale's SSCC",
                    new Element("00", "069733253918768274")))
                .or(() -> refused(engine.readBracketed("(00)069733253918768275", true), Reason.CHECK_DIGIT,
                    "an SSCC with a wrong check digit"))
                .or(() -> refused(engine.readBracketed("(37)50", true), Reason.REQUIRED_AI,
                    "a count alone, requisites checked"))
                .or(() -> read(engine.readBracketed("(37)50", false), "a count alone, requisites not checked",
                    new Element("37", "50")));
        }
    }

    /** Empty when the engine read {@code result} as {@code elements}, else what it read. */
    private static Optional<String> read(Result result, String what, Element... elements) {
        return result.equals(new Elements(List.of(elements))) ? Optional.empty()
            : Optional.of(what + " read as " + result);
    }

    /** Empty when the engine refused {@code result} for {@code reason}, else what it read. */
    private static Optional<String> refused(Result result, Reason reason, String what) {
        return result instanceof Refusal refusal && EngineRefusals.problemOf(refusal).reason() == reason
            ? Optional.empty() : Optional.of(what + " read as " + result + ", not refused for " + reason);
    }

    /**
     * {@code text} as the engine can read it: a character it would misread becomes {@link #MISREAD}, {@code ^}, one
     * for each UTF-16 unit. Those are control characters, {@code |}, which it reads as a composite symbol's separator,
     * and every character outside ASCII, whose UTF-8 bytes it would read one by one and echo back cut. The engine
     * takes {@code ^} for its own FNC1 and refuses it in the data of every AI ({@code gs1_aiValLengthContentCheck}),
     * after the data's length, so a code holding such a character is refused at that AI: for a bad character, or for
     * a wrong length when the data is too long or too short as well. Not {@code #}: CSET 39, which (8010) uses, allows
     * it.
     */
    static String forEngine(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            out.append(c < 0x20 || c == '|' || c > 0x7E ? MISREAD : c);
        }
        return out.toString();
    }

    /** An HRI line, {@code (AI) data} (data titles are off), as AI and data. */
    private static Optional<Element> element(String line) {
        int close = line.indexOf(')');
        if (!line.startsWith("(") || close < 2 || line.length() < close + 2 || line.charAt(close + 1) != ' ') {
            return Optional.empty();
        }
        return Optional.of(new Element(line.substring(1, close), line.substring(close + 2)));
    }
}
