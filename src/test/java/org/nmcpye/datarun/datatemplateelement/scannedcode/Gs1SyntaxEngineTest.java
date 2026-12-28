package org.nmcpye.datarun.datatemplateelement.scannedcode;

import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.datatemplateelement.scannedcode.CodeProblem.Reason;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The engine as the server uses it: what it is given, what it answers, and how its messages read as problems. The
 * native library is the one {@code process-classes} compiled, found through {@code java.library.path}.
 */
class Gs1SyntaxEngineTest {

    @Test
    void itReadsKnownCodesAsGs1Does() {
        assertThat(Gs1SyntaxEngine.selfCheckFault()).isEmpty();
    }

    /** Requisites are checked only when asked, on each call: an engine keeps its options, so each call sets them. */
    @Test
    void requisitesAreCheckedOnlyWhenAskedOnEachCall() {
        try (Gs1SyntaxEngine engine = Gs1SyntaxEngine.open()) {
            Gs1SyntaxEngine.Result checked = engine.readBracketed("(37)50", true);
            Gs1SyntaxEngine.Result unchecked = engine.readBracketed("(37)50", false);
            Gs1SyntaxEngine.Result checkedAgain = engine.readBracketed("(37)50", true);

            assertThat(checked).isEqualTo(new Gs1SyntaxEngine.Refusal(
                "Required AIs for AI (37) are not satisfied: 00"));
            assertThat(EngineRefusals.problemOf((Gs1SyntaxEngine.Refusal) checked).reason())
                .isEqualTo(Reason.REQUIRED_AI);
            assertThat(unchecked)
                .isEqualTo(new Gs1SyntaxEngine.Elements(List.of(new Gs1SyntaxEngine.Element("37", "50"))));
            assertThat(checkedAgain).isEqualTo(checked);
        }
    }

    @Test
    void itReadsElementStringsInTheInputsOrder() {
        try (Gs1SyntaxEngine engine = Gs1SyntaxEngine.open()) {
            assertThat(engine.readBracketed("(01)06973325391877(21)A1(10)B\\(1", false)).isEqualTo(
                new Gs1SyntaxEngine.Elements(List.of(new Gs1SyntaxEngine.Element("01", "06973325391877"),
                    new Gs1SyntaxEngine.Element("21", "A1"), new Gs1SyntaxEngine.Element("10", "B(1"))));
        }
    }

    /** What the engine would misread becomes {@code ^}, one for each UTF-16 unit, which it refuses in any AI's data. */
    @Test
    void controlCharactersTheCompositeSeparatorAndNonAsciiBecomeACharacterTheEngineRefuses() {
        assertThat(Gs1SyntaxEngine.forEngine("A\u0000B|C\u00e9D\u0645E~\u007f\ud83d\ude00"))
            .isEqualTo("A^B^C^D^E~^^^");
        try (Gs1SyntaxEngine engine = Gs1SyntaxEngine.open()) {
            Gs1SyntaxEngine.Result refused = engine.readBracketed("(10)A|B", false);

            assertThat(refused).isEqualTo(new Gs1SyntaxEngine.Refusal("AI (10) contains illegal ^ character"));
            assertThat(EngineRefusals.problemOf((Gs1SyntaxEngine.Refusal) refused).reason())
                .isEqualTo(Reason.BAD_CHARACTER);
        }
    }

    /**
     * Refused wherever it stands, in every AI's data: in (8010) too, whose character set, CSET 39, allows {@code #},
     * so a code holding a character outside ASCII there was accepted while {@code #} stood for it.
     */
    @Test
    void aCharacterTheEngineWouldMisreadIsRefusedInAnyAisData() {
        try (Gs1SyntaxEngine engine = Gs1SyntaxEngine.open()) {
            assertThat(engine.readBracketed("(8010)0697332#", false)).as("CSET 39 allows #")
                .isInstanceOf(Gs1SyntaxEngine.Elements.class);
            assertThat(engine.readBracketed("(8010)0697332\u00e9", false))
                .isEqualTo(new Gs1SyntaxEngine.Refusal("AI (8010) contains illegal ^ character"));
        }
        assertThat(ScannedCodeCheck.problemOf("(00)069733253918768274(8010)0697332\u00e9", null)
            .map(CodeProblem::reason)).contains(Reason.BAD_CHARACTER);
    }

    @Test
    void itIsNeverGivenMoreThanItReads() {
        try (Gs1SyntaxEngine engine = Gs1SyntaxEngine.open()) {
            assertThat(engine.readBracketed("(10)" + "A".repeat(Gs1SyntaxEngine.MAX_INPUT), false))
                .isEqualTo(new Gs1SyntaxEngine.Refusal("Maximum data length is 8191 characters"));
        }
    }

    @Test
    void aClosedEngineIsNeverCalled() {
        Gs1SyntaxEngine engine = Gs1SyntaxEngine.open();
        engine.close();
        engine.close();

        assertThatThrownBy(() -> engine.readBracketed("(00)069733253918768274", true))
            .isInstanceOf(IllegalStateException.class);
    }

    /** Messages no vector meets, as the engine's tr_EN.h and its linters give them. */
    @Test
    void eachMessageNamesItsProblem() {
        Map<String, Reason> messages = Map.ofEntries(
            Map.entry("Too many AIs", Reason.BAD_LENGTH),
            Map.entry("No known AI is a prefix of: 9999...", Reason.UNKNOWN_AI),
            Map.entry("Multiple instances of AI (21) have different values", Reason.REPEATED_AI),
            Map.entry("Serial component must be present for AI (8003) when used with AI (8030)", Reason.REQUIRED_AI),
            Map.entry("AI (8007): The IBAN is invalid since the check characters are incorrect.", Reason.CHECK_DIGIT),
            Map.entry("AI (8013): The alphanumeric check-character pair are incorrect.", Reason.CHECK_DIGIT),
            Map.entry("AI (401): The GS1 Company Prefix is invalid.", Reason.BAD_CHARACTER),
            Map.entry("AI (8008): The time contains an illegal minute.", Reason.BAD_DATE),
            Map.entry("AI (4307): A valid ISO 3166 two-character country code is required.", Reason.BAD_VALUE),
            Map.entry("AI (7006): The date is too short.", Reason.BAD_LENGTH),
            Map.entry("AI (01) data has incorrect length", Reason.BAD_LENGTH),
            Map.entry("Failed to parse AI data", Reason.NOT_ELEMENT_STRINGS),
            Map.entry("Something no release says", Reason.NOT_ELEMENT_STRINGS));

        messages.forEach((message, reason) -> assertThat(
            EngineRefusals.problemOf(new Gs1SyntaxEngine.Refusal(message)).reason()).as(message).isEqualTo(reason));
    }
}
