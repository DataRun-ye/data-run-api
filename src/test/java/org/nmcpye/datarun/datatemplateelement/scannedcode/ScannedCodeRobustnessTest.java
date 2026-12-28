package org.nmcpye.datarun.datatemplateelement.scannedcode;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.datatemplateelement.scannedcode.CodeProblem.Reason;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The upload's code check, and the engine wrapper under it, as uploads meet them: many threads at once, and any text a
 * phone or an API caller may send. A native fault would stop the test's JVM, and with it the build.
 */
class ScannedCodeRobustnessTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path VECTORS = Path.of("docs/features/scanned-code/test-vectors.json");
    private static final int THREADS = 16;
    private static final int ROUNDS = 20;
    private static final int INPUTS = 3000;
    private static final int LONGEST = 9000;
    /** AIs a label holds, AIs with check characters, dates, country codes or requisites, and unknown ones. */
    private static final List<String> AIS = List.of("00", "01", "02", "10", "11", "17", "21", "37", "240", "253",
        "4307", "7003", "8003", "8007", "8010", "8013", "8030", "90", "99", "23", "0", "000", "9999", "123456");

    /** One check per value, each on an engine of its own: every thread's answers are those of one thread alone. */
    @Test
    void parallelReadsAgreeWithSerialReads() throws Exception {
        List<JsonNode> vectors = new ArrayList<>();
        JSON.readTree(VECTORS.toFile()).forEach(vectors::add);
        List<Optional<CodeProblem>> serial = new ArrayList<>();
        for (JsonNode vector : vectors) {
            serial.add(check(vector));
        }

        CountDownLatch start = new CountDownLatch(1);
        ConcurrentLinkedQueue<String> disagreements = new ConcurrentLinkedQueue<>();
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            List<Future<?>> threads = new ArrayList<>();
            for (int thread = 0; thread < THREADS; thread++) {
                Random order = new Random(thread);
                threads.add(pool.submit(() -> {
                    start.await();
                    List<Integer> indexes = new ArrayList<>();
                    for (int i = 0; i < vectors.size(); i++) {
                        indexes.add(i);
                    }
                    for (int round = 0; round < ROUNDS; round++) {
                        Collections.shuffle(indexes, order);
                        for (int i : indexes) {
                            Optional<CodeProblem> parallel = check(vectors.get(i));
                            if (!parallel.equals(serial.get(i))) {
                                disagreements.add(vectors.get(i).get("case").asText() + ": " + parallel);
                            }
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> thread : threads) {
                thread.get(5, TimeUnit.MINUTES);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(disagreements).isEmpty();
    }

    /**
     * Text of 0 to 9,000 characters, printable, control, outside ASCII (unpaired surrogates included), element strings
     * built from them, and the test vectors with a few characters changed, read by the upload's check and by the
     * wrapper directly, requisites checked or not: each is accepted or refused with a problem, and nothing else
     * escapes. The changed vectors take the engine past its first steps: it accepts some, and refuses the rest for
     * each kind of reason it has.
     */
    @Test
    void randomTextNeverEscapesTheWrapper() throws Exception {
        List<String> vectors = new ArrayList<>();
        JSON.readTree(VECTORS.toFile()).forEach(vector -> vectors.add(vector.get("input").textValue()));
        Random random = new Random(20261229);
        Set<Reason> engineReasons = EnumSet.noneOf(Reason.class);
        int engineAccepted = 0;
        ScanSettings settings = new ScanSettings();
        settings.setAccepts(List.of("TRADE_ITEM"));
        settings.setGtins(List.of("06973325391877"));
        for (int n = 0; n < INPUTS; n++) {
            String text = switch (random.nextInt(3)) {
                case 0 -> text(random, random.nextInt(LONGEST + 1));
                case 1 -> elementStrings(random, random.nextInt(LONGEST + 1));
                default -> changed(random, vectors.get(random.nextInt(vectors.size())));
            };

            for (ScanSettings scan : new ScanSettings[]{null, settings}) {
                ScannedCodeCheck.problemOf(text, scan).ifPresent(problem -> {
                    assertThat(problem.reason()).as(text).isNotNull();
                    assertThat(problem.message()).as(text).isNotBlank();
                });
            }
            for (boolean requisites : new boolean[]{true, false}) {
                try (Gs1SyntaxEngine engine = Gs1SyntaxEngine.open()) {
                    if (engine.readBracketed(text, requisites) instanceof Gs1SyntaxEngine.Refusal refusal) {
                        engineReasons.add(EngineRefusals.problemOf(refusal).reason());
                    } else {
                        engineAccepted++;
                    }
                }
            }
        }

        assertThat(engineReasons).contains(Reason.NOT_ELEMENT_STRINGS, Reason.UNKNOWN_AI, Reason.BAD_LENGTH,
            Reason.BAD_CHARACTER, Reason.CHECK_DIGIT, Reason.BAD_DATE, Reason.EXCLUDED_AI, Reason.REQUIRED_AI);
        assertThat(engineAccepted).isPositive();
    }

    private static Optional<CodeProblem> check(JsonNode vector) throws Exception {
        ScanSettings scan = vector.has("scan") ? JSON.treeToValue(vector.get("scan"), ScanSettings.class) : null;
        return ScannedCodeCheck.problemOf(vector.get("input").textValue(), scan);
    }

    /** {@code input} with up to four characters replaced, inserted or removed at random places. */
    private static String changed(Random random, String input) {
        StringBuilder out = new StringBuilder(input);
        for (int change = random.nextInt(5); change > 0; change--) {
            int at = random.nextInt(out.length() + 1);
            String character = random.nextBoolean() ? String.valueOf((char) ('0' + random.nextInt(10)))
                : text(random, 1);
            switch (random.nextInt(3)) {
                case 0 -> out.insert(at, character);
                case 1 -> out.replace(at, Math.min(at + 1, out.length()), character);
                default -> out.delete(at, Math.min(at + 1, out.length()));
            }
        }
        return out.toString();
    }

    /** Element strings, {@code (AI)data}, up to {@code length} characters, AIs and data both drawn at random. */
    private static String elementStrings(Random random, int length) {
        StringBuilder out = new StringBuilder();
        while (out.length() < length) {
            String ai = random.nextInt(10) == 0 ? text(random, random.nextInt(6))
                : AIS.get(random.nextInt(AIS.size()));
            int data = random.nextInt(random.nextBoolean() ? 20 : 120);
            out.append('(').append(ai).append(')').append(text(random, data));
        }
        return out.substring(0, Math.min(out.length(), length));
    }

    /** {@code length} characters from one alphabet: GS1's, printable ASCII, control, Arabic, or any UTF-16 unit. */
    private static String text(Random random, int length) {
        int alphabet = random.nextInt(5);
        StringBuilder out = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            out.append(switch (alphabet) {
                case 0 -> "0123456789ABCXYZabc-/#%()\\^|".charAt(random.nextInt(28));
                case 1 -> (char) (0x20 + random.nextInt(0x5F));
                case 2 -> random.nextInt(4) == 0 ? '\u007f' : (char) random.nextInt(0x20);
                case 3 -> (char) (0x0600 + random.nextInt(0x100));
                default -> (char) random.nextInt(0x10000);
            });
        }
        return out.toString();
    }
}
