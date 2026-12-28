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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The shared test vectors, {@code docs/features/scanned-code/test-vectors.json}: each input, with the field's
 * {@code scan} when the vector gives one, is accepted when the vector says valid, and otherwise refused for the
 * vector's reason. The app's tests read the same file.
 */
class ScannedCodeVectorsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path VECTORS = Path.of("docs/features/scanned-code/test-vectors.json");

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
}
