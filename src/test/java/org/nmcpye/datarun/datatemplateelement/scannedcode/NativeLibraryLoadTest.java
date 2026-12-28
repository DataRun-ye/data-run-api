package org.nmcpye.datarun.datatemplateelement.scannedcode;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.nmcpye.datarun.config.activation.ActivationSwitches;
import org.nmcpye.datarun.datatemplateelement.FormDataElementConf;
import org.nmcpye.datarun.datatemplateelement.enumeration.ValueType;
import org.nmcpye.datarun.jpa.datatemplate.TemplateVersionContext;
import org.nmcpye.datarun.jpa.datatemplate.dto.DataTemplateInstanceDto;
import org.nmcpye.datarun.jpa.datatemplate.service.DataTemplateInstanceService;
import org.nmcpye.datarun.jpa.datatemplate.service.TemplateVersionResolver;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Whether the server loads GS1's native library, measured in a JVM of its own, which no other test has loaded it in:
 * the two places that reach the engine run there as the application runs them, the startup check and an upload's code
 * check through the form version's resolver, and the JVM's mapped files ({@code /proc/self/maps}) say whether
 * {@code libgs1encoders.so} is in the process. With the scanned-code check off, nothing loads it, and a raw code is
 * accepted; on, both read codes with it, and the raw code is refused. Linux only, as the server's image is.
 */
class NativeLibraryLoadTest {

    private static final String LIBRARY = "libgs1encoders.so";
    private static final String MAPS = "/proc/self/maps";

    @TempDir
    Path work;

    @Test
    void withTheCheckOffNoNativeCodeIsLoaded() throws Exception {
        assertThat(probe("not-set")).containsExactly("raw code refused: false", "library loaded: false");
        assertThat(probe("false")).containsExactly("raw code refused: false", "library loaded: false");
    }

    @Test
    void withTheCheckOnTheEngineIsLoadedAndReadsCodes() throws Exception {
        assertThat(probe("true")).containsExactly("raw code refused: true", "library loaded: true");
    }

    /** Runs {@link Probe} in a new JVM with this one's class path and library path; the lines it reports. */
    private List<String> probe(String setting) throws Exception {
        assumeTrue(Files.isReadable(Path.of(MAPS)), "the process's mapped files are readable (Linux)");
        Path arguments = work.resolve("probe-" + setting + ".args");
        Files.writeString(arguments, "-cp \"" + System.getProperty("java.class.path") + "\"\n");
        Path output = work.resolve("probe-" + setting + ".out");
        Process process = new ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx256m",
            "-Djava.library.path=" + System.getProperty("java.library.path"),
            "@" + arguments, Probe.class.getName(), setting)
            .redirectErrorStream(true).redirectOutput(output.toFile()).start();

        boolean ended = process.waitFor(90, TimeUnit.SECONDS);
        if (!ended) {
            process.destroyForcibly();
        }
        String printed = Files.readString(output, StandardCharsets.UTF_8);
        assertThat(ended).as("the probe ended: " + printed).isTrue();
        assertThat(process.exitValue()).as(printed).isZero();
        return printed.lines().filter(line -> line.startsWith(Probe.REPORT))
            .map(line -> line.substring(Probe.REPORT.length())).toList();
    }

    /**
     * The probe's JVM: the setting ({@code not-set}, {@code false} or {@code true}) as its argument; it reports what
     * it found on lines that start with {@value #REPORT}.
     */
    static final class Probe {

        static final String REPORT = "probe: ";

        public static void main(String[] args) throws Exception {
            ActivationSwitches switches = args[0].equals("not-set") ? ScanCheckSwitches.notSet()
                : ScanCheckSwitches.set(Boolean.parseBoolean(args[0]));

            new Gs1SyntaxEngineStartupCheck(switches).engineReadsKnownCodes();
            TemplateVersionContext version = new TemplateVersionResolver(formService(), switches)
                .resolveByUid("formUid0001", "version0001");
            JsonNode upload = new ObjectMapper().readTree(
                "{\"barcode\": \"]C100069733253918768274\", \"net\": \"(01)06973325391877(21)A1\"}");
            boolean refused = version.scannedCodeRefusal(upload, null).isPresent();

            System.out.println(REPORT + "raw code refused: " + refused);
            System.out.println(REPORT + "library loaded: " + Files.readString(Path.of(MAPS)).contains(LIBRARY));
        }

        /**
         * The form version service, holding one version with two scanned fields: {@code net} first, whose code passes,
         * so that a check on reads it with the engine, then {@code barcode}.
         */
        private static DataTemplateInstanceService formService() {
            DataTemplateInstanceDto form = new DataTemplateInstanceDto("formUid0001", "version0001", 1, "receipt",
                null, null, null, List.of(scanned("net"), scanned("barcode")), List.of());
            return (DataTemplateInstanceService) Proxy.newProxyInstance(
                DataTemplateInstanceService.class.getClassLoader(), new Class<?>[]{DataTemplateInstanceService.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("findByTemplateAndVersionUid")) {
                        return Optional.of(form);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        }

        private static FormDataElementConf scanned(String name) {
            FormDataElementConf field = new FormDataElementConf();
            field.setId(("sc" + name + "00000000000").substring(0, 11));
            field.setName(name);
            field.setPath(name);
            field.setType(ValueType.ScannedCode);
            return field;
        }
    }
}
