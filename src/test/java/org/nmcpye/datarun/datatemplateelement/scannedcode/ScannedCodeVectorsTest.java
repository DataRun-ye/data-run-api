package org.nmcpye.datarun.datatemplateelement.scannedcode;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The shared test vectors, {@code docs/features/scanned-code/test-vectors.json}: each input, with the field's
 * {@code scan} when the vector gives one, is accepted when the vector says valid, and otherwise refused for the
 * vector's reason. The app's tests read the same file. GS1's engine alone judges each one as the vector says too, but
 * for DataRun's own rules, which come on top of GS1's.
 */
class ScannedCodeVectorsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path VECTORS = Path.of("docs/features/scanned-code/test-vectors.json");
    /** DataRun's rules on a code GS1 accepts: normalized (sorted), naming one thing, of a level and product taken. */
    private static final Set<String> DATARUN_RULES =
        Set.of("NOT_SORTED", "NO_INSTANCE", "LEVEL_NOT_ACCEPTED", "PRODUCT_NOT_ACCEPTED");

    static List<Arguments> vectors() throws IOException {
        List<Arguments> vectors = new ArrayList<>();
        for (JsonNode vector : JSON.readTree(VECTORS.toFile())) {
            vectors.add(Arguments.of(vector.get("case").asText(), vector));
        }
        return vectors;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("vectors")
    void eachVectorIsJudgedAsItSays(String name, JsonNode vector) throws IOException {
        ScanSettings scan = vector.has("scan") ? JSON.treeToValue(vector.get("scan"), ScanSettings.class) : null;

        Optional<CodeProblem> problem = ScannedCodeCheck.problemOf(vector.get("input").textValue(), scan);

        if (vector.get("valid").asBoolean()) {
            assertThat(problem).as("accepted").isEmpty();
            assertThat(vector.get("reason").isNull()).as("a valid vector has no reason").isTrue();
        } else {
            assertThat(problem.map(refused -> refused.reason().name())).contains(vector.get("reason").asText());
        }
    }

    /**
     * GS1's engine alone, with its associations checked: it accepts a valid code and one refused only for DataRun's
     * rules, and refuses every other for the vector's reason. A raw scan is the camera's form, never given to it as
     * element strings; an AI repeated with the same value is one GS1 lets a label repeat, which DataRun's normalized
     * form does not; and empty data at the end the engine cannot parse at all, which DataRun names a wrong length.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("vectors")
    void gs1sEngineJudgesEachVectorAsItSays(String name, JsonNode vector) {
        String reason = vector.get("reason").asText();
        if ("RAW_SCAN".equals(reason)) {
            return;
        }
        Gs1SyntaxEngine.Result result;
        try (Gs1SyntaxEngine engine = Gs1SyntaxEngine.open()) {
            result = engine.readBracketed(vector.get("input").textValue(), true);
        }

        if (vector.get("valid").asBoolean() || DATARUN_RULES.contains(reason)) {
            assertThat(result).as("accepted").isInstanceOf(Gs1SyntaxEngine.Elements.class);
        } else if (result instanceof Gs1SyntaxEngine.Refusal refusal) {
            String found = EngineRefusals.problemOf(refusal).reason().name();
            if (refusal.message().equals("Failed to parse AI data") && "BAD_LENGTH".equals(reason)) {
                assertThat(name).as("refused, but unnamed: only empty data").contains("empty");
            } else {
                assertThat(found).as(refusal.message()).isEqualTo(reason);
            }
        } else {
            assertThat(reason).as("accepted by GS1: only a repeat of the same value").isEqualTo("REPEATED_AI");
            assertThat(name).contains("the same value");
        }
    }
}
