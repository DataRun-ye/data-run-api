package org.nmcpye.datarun.jpa.option;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.nmcpye.datarun.jpa.option.OptionListRule.Placed;
import org.nmcpye.datarun.jpa.option.OptionListRule.Requested;
import org.nmcpye.datarun.jpa.option.OptionListRule.Result;
import org.nmcpye.datarun.jpa.option.OptionListRule.Stored;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * The option-list rule, as tables: a set holding ONE, TWO and THREE, live, and OLD, removed; each row a requested
 * list and what the save leaves. Ids and codes are invented.
 */
class OptionListRuleTest {

    private static final Stored ONE = new Stored("ov-1", "uOne000001", "ONE", false);
    private static final Stored TWO = new Stored("ov-2", "uTwo000001", "TWO", false);
    private static final Stored THREE = new Stored("ov-3", "uThree0001", "THREE", false);
    private static final Stored OLD = new Stored("ov-0", "uOld000001", "OLD", true);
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

    // ------------------------------------------------------------------------------------------------ helpers

    /** "position code keeps|restores|new id". */
    private static String describe(Placed placed) {
        String what = placed.keeps() == null ? "new"
            : (placed.keeps().removed() ? "restores " : "keeps ") + placed.keeps().id();
        return placed.position() + " " + placed.code() + " " + what;
    }

    /** As the admin's copy lists a stored option: its id, uid and code. */
    private static Requested listed(Stored option) {
        return new Requested(option.id(), option.uid(), option.code());
    }

    /** By its uid alone. */
    private static Requested byUid(Stored option) {
        return new Requested(null, option.uid(), option.code());
    }

    /** A new option: no id; a uid of its own, as every option read from a request gets one. */
    private static Requested fresh(String code) {
        return new Requested(null, "nu-" + code, code);
    }

    private static Requested recoded(Stored option, String code) {
        return new Requested(option.id(), option.uid(), code);
    }
}
