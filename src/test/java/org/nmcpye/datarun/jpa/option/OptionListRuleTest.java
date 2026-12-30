package org.nmcpye.datarun.jpa.option;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.nmcpye.datarun.jpa.option.OptionListRule.Placed;
import org.nmcpye.datarun.jpa.option.OptionListRule.Requested;
import org.nmcpye.datarun.jpa.option.OptionListRule.Result;
import org.nmcpye.datarun.jpa.option.OptionListRule.Stored;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * The option-list rule, as tables: a set holding ONE, TWO and THREE, live, and OLD, removed; each row a requested
 * list and what the save leaves. Ids, codes and descriptions are invented.
 */
class OptionListRuleTest {

    private static final Stored ONE = new Stored("ov-1", "uOne000001", "ONE", "first", Map.of("k", 1), false);
    private static final Stored TWO = new Stored("ov-2", "uTwo000001", "TWO", "second", null, false);
    private static final Stored THREE = new Stored("ov-3", "uThree0001", "THREE", null, null, false);
    private static final Stored OLD = new Stored("ov-0", "uOld000001", "OLD", "removed", Map.of("k", 0), true);
    private static final List<Stored> SET = List.of(ONE, TWO, THREE, OLD);

    // ------------------------------------------------------------------------------------------- what the set holds

    static Stream<Arguments> lists() {
        return Stream.of(
            arguments("the same list keeps every option at its place",
                List.of(listed(ONE), listed(TWO), listed(THREE)),
                List.of("1 ONE keeps ov-1", "2 TWO keeps ov-2", "3 THREE keeps ov-3"), List.of()),
            arguments("leaving out the first option removes it; the others move up",
                List.of(listed(TWO), listed(THREE)),
                List.of("1 TWO keeps ov-2", "2 THREE keeps ov-3"), List.of("ov-1")),
            arguments("leaving out the middle option removes it",
                List.of(listed(ONE), listed(THREE)),
                List.of("1 ONE keeps ov-1", "2 THREE keeps ov-3"), List.of("ov-2")),
            arguments("leaving out the last option removes it",
                List.of(listed(ONE), listed(TWO)),
                List.of("1 ONE keeps ov-1", "2 TWO keeps ov-2"), List.of("ov-3")),
            arguments("a list in another order gives the options that order",
                List.of(listed(THREE), listed(ONE), listed(TWO)),
                List.of("1 THREE keeps ov-3", "2 ONE keeps ov-1", "3 TWO keeps ov-2"), List.of()),
            arguments("an option named by its uid alone is that option",
                List.of(byUid(ONE), byUid(TWO), byUid(THREE)),
                List.of("1 ONE keeps ov-1", "2 TWO keeps ov-2", "3 THREE keeps ov-3"), List.of()),
            arguments("an option named by neither is new, appended where it stands",
                List.of(listed(ONE), fresh("FOUR"), listed(TWO), listed(THREE)),
                List.of("1 ONE keeps ov-1", "2 FOUR new", "3 TWO keeps ov-2", "4 THREE keeps ov-3"), List.of()),
            arguments("listing a removed option restores it",
                List.of(listed(ONE), listed(TWO), listed(THREE), listed(OLD)),
                List.of("1 ONE keeps ov-1", "2 TWO keeps ov-2", "3 THREE keeps ov-3", "4 OLD restores ov-0"),
                List.of()),
            arguments("a new option may take a removed option's code; the removed one stays removed",
                List.of(listed(ONE), listed(TWO), listed(THREE), fresh("OLD")),
                List.of("1 ONE keeps ov-1", "2 TWO keeps ov-2", "3 THREE keeps ov-3", "4 OLD new"), List.of()),
            arguments("a new option may take the code of a live one the list leaves out, which is removed",
                List.of(fresh("ONE"), listed(TWO), listed(THREE)),
                List.of("1 ONE new", "2 TWO keeps ov-2", "3 THREE keeps ov-3"), List.of("ov-1")),
            arguments("an empty list removes every live option",
                List.of(),
                List.of(), List.of("ov-1", "ov-2", "ov-3")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("lists")
    void aSaveLeavesTheSetWithTheListedOptionsInOrder(String rule, List<Requested> requested, List<String> holds,
                                                      List<String> removes) {
        Result result = OptionListRule.apply(SET, requested);

        assertThat(result.options()).extracting(OptionListRuleTest::describe).containsExactlyElementsOf(holds);
        assertThat(result.removes()).extracting(Stored::id).containsExactlyElementsOf(removes);
    }

    @Test
    void aNewSetHoldsEveryListedOptionAsNew() {
        Result result = OptionListRule.apply(List.of(), List.of(fresh("RED"), fresh("GREEN")));

        assertThat(result.options()).extracting(OptionListRuleTest::describe)
            .containsExactly("1 RED new", "2 GREEN new");
        assertThat(result.removes()).isEmpty();
    }

    @Test
    void aCodeSentAsNothingForAStoredOptionKeepsItsCode() {
        Placed placed = OptionListRule.apply(SET, List.of(recoded(TWO, null))).options().get(0);

        assertThat(placed.code()).isEqualTo("TWO");
    }

    // ------------------------------------------------------------------------------ description and properties

    static Stream<Arguments> descriptions() {
        Map<String, Object> given = Map.of("k", 9);
        return Stream.of(
            arguments("a stored option the request does not describe keeps its description and properties",
                listed(ONE), "first", Map.of("k", 1)),
            arguments("a description sent as null clears it; properties not named are kept",
                named(listed(ONE), true, null, false, null), null, Map.of("k", 1)),
            arguments("properties named replace the stored ones; a description not named is kept",
                named(listed(ONE), false, null, true, given), "first", given),
            arguments("both named replace both",
                named(listed(ONE), true, "new words", true, given), "new words", given),
            arguments("a restored option not described gets its stored description and properties back",
                listed(OLD), "removed", Map.of("k", 0)),
            arguments("a new option not described holds neither",
                fresh("FOUR"), null, null),
            arguments("a new option holds what the request gives it",
                named(fresh("FOUR"), true, "fourth", true, given), "fourth", given));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("descriptions")
    void aSaveChangesADescriptionOrPropertiesOnlyWhereTheRequestNamesThem(String rule, Requested option,
                                                                         String description,
                                                                         Map<String, Object> properties) {
        Placed placed = OptionListRule.apply(SET, List.of(option)).options().get(0);

        assertThat(placed.description()).isEqualTo(description);
        assertThat(placed.properties()).isEqualTo(properties);
    }

    // ------------------------------------------------------------------------------------------------ helpers

    /** "position code keeps|restores|new id". */
    private static String describe(Placed placed) {
        String what = placed.keeps() == null ? "new"
            : (placed.keeps().removed() ? "restores " : "keeps ") + placed.keeps().id();
        return placed.position() + " " + placed.code() + " " + what;
    }

    /** As the admin's copy lists a stored option: its id, uid and code, nothing else named. */
    private static Requested listed(Stored option) {
        return new Requested(option.id(), option.uid(), option.code(), false, null, false, null);
    }

    /** By its uid alone. */
    private static Requested byUid(Stored option) {
        return new Requested(null, option.uid(), option.code(), false, null, false, null);
    }

    /** A new option: no id; a uid of its own, as every option read from a request gets one. */
    private static Requested fresh(String code) {
        return new Requested(null, "nu-" + code, code, false, null, false, null);
    }

    private static Requested recoded(Stored option, String code) {
        return new Requested(option.id(), option.uid(), code, false, null, false, null);
    }

    private static Requested named(Requested option, boolean namesDescription, String description,
                                   boolean namesProperties, Map<String, Object> properties) {
        return new Requested(option.id(), option.uid(), option.code(), namesDescription, description,
            namesProperties, properties == null ? null : new HashMap<>(properties));
    }
}
