package org.nmcpye.datarun.datatemplateelement.scannedcode;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The engine's startup check, by the scanned-code check's switch: off, as it is unless set, it reads nothing, so no
 * native code is loaded; on, a library that reads a known code wrongly stops the start, and the engine built here lets
 * it start. That no native code is loaded with the switch off is measured in a JVM of its own
 * ({@link NativeLibraryLoadTest}).
 */
class Gs1SyntaxEngineStartupCheckTest {

    @Test
    void theCheckIsOffUnlessSetOn() {
        assertThat(ScanCheckSwitches.notSet().isOn(ScannedCodeCheckSwitch.SCANNED_CODE_CHECK)).isFalse();
        assertThat(ScanCheckSwitches.set(false).isOn(ScannedCodeCheckSwitch.SCANNED_CODE_CHECK)).isFalse();
        assertThat(ScanCheckSwitches.set(true).isOn(ScannedCodeCheckSwitch.SCANNED_CODE_CHECK)).isTrue();
    }

    @Test
    void offItReadsNothing() {
        AtomicInteger reads = new AtomicInteger();
        Supplier<Optional<String>> faulty = () -> {
            reads.incrementAndGet();
            return Optional.of("a net read as nothing");
        };

        new Gs1SyntaxEngineStartupCheck(ScanCheckSwitches.notSet(), faulty).engineReadsKnownCodes();
        new Gs1SyntaxEngineStartupCheck(ScanCheckSwitches.set(false), faulty).engineReadsKnownCodes();

        assertThat(reads).hasValue(0);
    }

    @Test
    void onAnEngineThatReadsAKnownCodeWronglyStopsTheStart() {
        Gs1SyntaxEngineStartupCheck check = new Gs1SyntaxEngineStartupCheck(ScanCheckSwitches.set(true),
            () -> Optional.of("a net read as nothing"));

        assertThatThrownBy(check::engineReadsKnownCodes).isInstanceOf(IllegalStateException.class)
            .hasMessage("GS1's Syntax Engine reads known codes wrongly: a net read as nothing");
    }

    @Test
    void onTheEngineBuiltHereLetsItStart() {
        assertThatCode(new Gs1SyntaxEngineStartupCheck(ScanCheckSwitches.set(true))::engineReadsKnownCodes)
            .doesNotThrowAnyException();
    }
}
