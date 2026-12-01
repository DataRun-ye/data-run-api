package org.nmcpye.datarun.submission.normalized;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How a stored text names an option of a set: by code exactly, by a translated label ignoring case and surrounding
 * spaces, or by code ignoring case and surrounding spaces; a live option before a deleted one; and nothing when the
 * text names several. Codes and labels are invented.
 */
class OptionSetDefinitionTest {

    private static OptionDefinition option(String id, String code, boolean deleted, String... labels) {
        return new OptionDefinition(id, code, List.of(labels), deleted);
    }

    @Test
    void aCodeNamesItsOptionExactly() {
        OptionSetDefinition set = new OptionSetDefinition("s", List.of(
            option("o1", "net", false, "Net", "ناموسية"), option("o2", "spray", false, "Spray")));

        assertThat(set.idOfCode("net")).isEqualTo("o1");
        assertThat(set.idOfCode("spray")).isEqualTo("o2");
        assertThat(set.idOfCode("Net")).as("a code compares exactly").isNull();
        assertThat(set.idOfCode(" net")).isNull();
        assertThat(set.idOfCode("other")).isNull();
        assertThat(set.idOfCode(null)).isNull();
    }

    @Test
    void aLabelNamesItsOptionIgnoringCaseAndSurroundingSpacesInAnyLocale() {
        OptionSetDefinition set = new OptionSetDefinition("s", List.of(
            option("o1", "net", false, "Bed net", "ناموسية"), option("o2", "spray", false, "Spray")));

        assertThat(set.idOfLabel("Bed net")).isEqualTo("o1");
        assertThat(set.idOfLabel("  BED NET ")).isEqualTo("o1");
        assertThat(set.idOfLabel("ناموسية")).as("another locale's label").isEqualTo("o1");
        assertThat(set.idOfLabel("spray")).isEqualTo("o2");
        assertThat(set.idOfLabel("Bed")).isNull();
        assertThat(set.idOfLabel("")).isNull();
        assertThat(set.idOfLabel(null)).isNull();
    }

    @Test
    void aCodeIgnoringCaseAndSurroundingSpacesNamesItsOptionWhenUniqueInTheSet() {
        OptionSetDefinition set = new OptionSetDefinition("s", List.of(
            option("o1", "net", false), option("o2", "AB", false), option("o3", "ab", false),
            option("o4", "Spray ", false), option("old", "YES", true), option("new", "yes", false)));

        assertThat(set.idOfCodeIgnoringCase(" NET ")).isEqualTo("o1");
        assertThat(set.idOfCodeIgnoringCase("spray")).as("the option's code has a space too").isEqualTo("o4");
        assertThat(set.idOfCodeIgnoringCase("Ab")).as("two live options' codes differ only in case").isNull();
        assertThat(set.idOfCodeIgnoringCase(" Yes")).as("a live option before a deleted one").isEqualTo("new");
        assertThat(set.idOfCodeIgnoringCase("nets")).isNull();
        assertThat(set.idOfCodeIgnoringCase(" ")).isNull();
        assertThat(set.idOfCodeIgnoringCase(null)).isNull();
    }

    @Test
    void aLiveOptionIsNamedBeforeADeletedOneAndALoneDeletedOneStillIs() {
        OptionSetDefinition set = new OptionSetDefinition("s", List.of(
            option("old", "net", true, "Net"), option("new", "net", false, "Net"),
            option("gone", "spray", true, "Spray")));

        assertThat(set.idOfCode("net")).isEqualTo("new");
        assertThat(set.idOfLabel("net")).isEqualTo("new");
        assertThat(set.idOfCode("spray")).as("only a deleted option has it").isEqualTo("gone");
        assertThat(set.idOfLabel("Spray")).isEqualTo("gone");
    }

    @Test
    void aTextNamingSeveralOptionsNamesNone() {
        OptionSetDefinition set = new OptionSetDefinition("s", List.of(
            option("o1", "a", false, "Both"), option("o2", "b", false, "both"),
            option("d1", "c", true), option("d2", "c", true),
            option("o3", "d", false, "Twice", "twice ")));

        assertThat(set.idOfLabel("Both")).as("two live options").isNull();
        assertThat(set.idOfCode("c")).as("two deleted options and no live one").isNull();
        assertThat(set.idOfLabel("TWICE")).as("one option labelled twice is still one").isEqualTo("o3");
    }
}
