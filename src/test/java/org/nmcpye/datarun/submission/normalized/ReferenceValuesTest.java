package org.nmcpye.datarun.submission.normalized;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.datatemplateelement.enumeration.ValueType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Reference values as the feed publishes them: options, teams, org units and list entries as ids, what names nothing
 * kept whole and apart, and every other value as stored. Ids, codes and labels are invented.
 */
class ReferenceValuesTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static FieldDefinition field(String id, ValueType type, String optionSetId) {
        return new FieldDefinition(id, id, null, type, type == null ? null : type.name(), id, null, optionSetId, null,
            null);
    }

    private static OptionDefinition option(String id, String code, String... labels) {
        return new OptionDefinition(id, code, List.of(labels), false);
    }

    /** Version 1 names another option set for the single-select than version 2, the pinned one. */
    private static final FormDefinition FORM = FormDefinition.of("form", List.of(
        new FormVersionDefinition("v1", 1, List.of(), List.of(field("choice", ValueType.SelectOne, "set-old"))),
        new FormVersionDefinition("v2", 2, List.of(), List.of(
            field("choice", ValueType.SelectOne, "set-new"),
            field("choices", ValueType.SelectMulti, "set-multi"),
            field("team", ValueType.Team, null),
            field("place", ValueType.OrganisationUnit, null),
            field("entry", ValueType.Reference, null),
            field("activity", ValueType.Activity, null),
            field("user", ValueType.Username, null),
            field("entity", ValueType.Entity, null),
            field("text", ValueType.Text, null),
            field("count", ValueType.Integer, null),
            field("untyped", null, null)))),
        List.of(
            new OptionSetDefinition("set-new", List.of(option("opt-a", "a"))),
            new OptionSetDefinition("set-old", List.of(option("opt-x", "x"))),
            new OptionSetDefinition("set-multi", List.of(option("opt-m1", "m1", "Alpha", "ألفا"),
                option("opt-m2", "m2", "Beta")))));

    /**
     * A lookup that knows one team (by uid and by id), one org unit, one list entry, one activity (by uid and by id)
     * and one user (by its login in either case, as the login rule finds it), and counts its calls.
     */
    private static final class Lookup implements ReferenceValues.Lookup {
        private final List<Set<String>> calls = new ArrayList<>();

        @Override
        public Map<String, String> teamIds(Set<String> stored) {
            calls.add(stored);
            return known(stored, Map.of("fpTeam00001", "team-1", "team-1", "team-1"));
        }

        @Override
        public Map<String, String> orgUnitIds(Set<String> stored) {
            calls.add(stored);
            return known(stored, Map.of("ou-1", "ou-1"));
        }

        @Override
        public Map<String, String> listEntryIds(Set<String> stored) {
            calls.add(stored);
            return known(stored, Map.of("entryUid001", "entry-1"));
        }

        @Override
        public Map<String, String> activityIds(Set<String> stored) {
            calls.add(stored);
            return known(stored, Map.of("activUid001", "activity-1", "activity-1", "activity-1"));
        }

        @Override
        public Map<String, String> userIds(Set<String> logins) {
            calls.add(logins);
            return known(logins, Map.of("collector", "user-1", "Collector", "user-1"));
        }

        private static Map<String, String> known(Set<String> stored, Map<String, String> ids) {
            Map<String, String> found = new HashMap<>();
            stored.forEach(text -> {
                if (ids.containsKey(text)) {
                    found.put(text, ids.get(text));
                }
            });
            return found;
        }
    }

    private static JsonNode json(String text) {
        try {
            return JSON.readTree(text);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static FieldValue value(String fieldId, String json, String formVersionId) {
        ValueType type = FORM.versionById("v2").orElseThrow().fields().stream()
            .filter(field -> field.id().equals(fieldId)).findFirst().orElseThrow().valueType();
        return new FieldValue(fieldId, null, fieldId, json(json), type, null, formVersionId,
            "v2".equals(formVersionId));
    }

    private static NormalizedRow row(String id, FieldValue... values) {
        return new NormalizedRow(id, RowIdOrigin.STORED, id, null, "section", "rows", 1, List.of(values), List.of());
    }

    @Test
    void eachKindOfReferenceIsPublishedAsAnIdAndWhatNamesNothingIsKeptWholeApart() {
        List<FieldValue> top = List.of(
            value("choice", "\"x\"", "v2"),
            value("choices", "[\"Alpha\", \"m2\", \"nothing\"]", "v2"),
            value("team", "\"fpTeam00001\"", "v2"),
            value("place", "\"ou-1\"", "v2"),
            value("entry", "\"entryUid001\"", "v2"),
            value("text", "\"free\"", "v2"),
            value("count", "3", "v2"),
            value("untyped", "{\"kept\": true}", "v2"));
        NormalizedRow first = row("r1", value("choice", "\"a\"", "v2"), value("choices", "[]", "v2"),
            value("team", "\"team-1\"", "v2"));
        NormalizedRow second = row("r2", value("choice", "\"zzz\"", "v2"), value("choices", "[\"nothing\"]", "v2"),
            value("team", "\"noSuchTeam1\"", "v2"));
        NormalizedRow third = row("r3", value("choice", "5", "v2"), value("choices", "\"m1\"", "v2"),
            value("entry", "\"noSuchEntry\"", "v2"));
        NormalizedSubmission normalized = new NormalizedSubmission("s", "form", "v2", top, List.of(),
            List.of(first, second, third), Map.of());
        Lookup lookup = new Lookup();

        ReferenceValues references = ReferenceValues.of(normalized, FORM, lookup);

        ReferenceValues.Container published = references.publish(top);
        assertThat(published.fieldValues()).isEqualTo(json("""
            {"choice": "opt-x", "choices": ["opt-m1", "opt-m2"], "team": "team-1", "place": "ou-1",
             "entry": "entry-1", "text": "free", "count": 3, "untyped": {"kept": true}}"""));
        assertThat(published.unresolvedValues()).as("a multi-select's elements that name nothing, in stored order")
            .isEqualTo(json("{\"choices\": [\"nothing\"]}"));
        assertThat(published.unresolved()).isEqualTo(1);

        ReferenceValues.Container inFirst = references.publish(first.values());
        assertThat(inFirst.fieldValues()).as("an empty multi-select stays empty")
            .isEqualTo(json("{\"choice\": \"opt-a\", \"choices\": [], \"team\": \"team-1\"}"));
        assertThat(inFirst.unresolvedValues()).isNull();
        assertThat(inFirst.unresolved()).isZero();

        ReferenceValues.Container inSecond = references.publish(second.values());
        assertThat(inSecond.fieldValues()).isEqualTo(json("{}"));
        assertThat(inSecond.unresolvedValues())
            .isEqualTo(json("{\"choice\": \"zzz\", \"choices\": [\"nothing\"], \"team\": \"noSuchTeam1\"}"));
        assertThat(inSecond.unresolved()).isEqualTo(3);

        ReferenceValues.Container inThird = references.publish(third.values());
        assertThat(inThird.fieldValues()).isEqualTo(json("{}"));
        assertThat(inThird.unresolvedValues()).as("values of another shape kept whole")
            .isEqualTo(json("{\"choice\": 5, \"choices\": \"m1\", \"entry\": \"noSuchEntry\"}"));
        assertThat(inThird.unresolved()).isEqualTo(3);

        assertThat(lookup.calls).as("each kind looked up once, for the whole submission").containsExactly(
            Set.of("fpTeam00001", "team-1", "noSuchTeam1"), Set.of("ou-1"), Set.of("entryUid001", "noSuchEntry"));
    }

    /**
     * An activity by uid or id; a user by login, as the login rule finds it, and never as login text: a value
     * naming no user, of any shape, is kept apart as a marker; an entity, which has no target, always kept apart.
     */
    @Test
    void anActivityAndAUserArePublishedAsIdsAndAnEntityIsAlwaysKeptApart() {
        List<FieldValue> top = List.of(value("activity", "\"activUid001\"", "v2"), value("user", "\"Collector\"", "v2"),
            value("entity", "\"anything\"", "v2"));
        NormalizedRow known = row("r1", value("activity", "\"activity-1\"", "v2"), value("user", "\"collector\"", "v2"),
            value("entity", "{\"kind\": \"x\"}", "v2"));
        NormalizedRow unknown = row("r2", value("activity", "\"noSuchActiv\"", "v2"),
            value("user", "\"nobody-here\"", "v2"));
        NormalizedRow otherShape = row("r3", value("user", "[\"collector\", \"nobody-here\"]", "v2"));
        NormalizedSubmission normalized = new NormalizedSubmission("s", "form", "v2", top, List.of(),
            List.of(known, unknown, otherShape), Map.of());
        Lookup lookup = new Lookup();

        ReferenceValues references = ReferenceValues.of(normalized, FORM, lookup);

        ReferenceValues.Container published = references.publish(top);
        assertThat(published.fieldValues()).isEqualTo(json("{\"activity\": \"activity-1\", \"user\": \"user-1\"}"));
        assertThat(published.unresolvedValues()).as("an entity names no target")
            .isEqualTo(json("{\"entity\": \"anything\"}"));
        assertThat(published.unresolved()).isEqualTo(1);
        ReferenceValues.Container inKnown = references.publish(known.values());
        assertThat(inKnown.fieldValues()).isEqualTo(json("{\"activity\": \"activity-1\", \"user\": \"user-1\"}"));
        assertThat(inKnown.unresolvedValues()).isEqualTo(json("{\"entity\": {\"kind\": \"x\"}}"));
        ReferenceValues.Container inUnknown = references.publish(unknown.values());
        assertThat(inUnknown.fieldValues()).as("no login text is published").isEqualTo(json("{}"));
        assertThat(inUnknown.unresolvedValues()).as("a login naming no user is kept apart as the marker")
            .isEqualTo(json("{\"activity\": \"noSuchActiv\", \"user\": \"LOGIN_WITHHELD\"}"));
        assertThat(inUnknown.unresolved()).isEqualTo(2);
        ReferenceValues.Container inOtherShape = references.publish(otherShape.values());
        assertThat(inOtherShape.fieldValues()).isEqualTo(json("{}"));
        assertThat(inOtherShape.unresolvedValues()).as("a value of another shape holds no login text either")
            .isEqualTo(json("{\"user\": \"LOGIN_WITHHELD\"}"));
        assertThat(inOtherShape.unresolved()).isOne();
        assertThat(lookup.calls).as("entities are never looked up").containsExactly(
            Set.of("activUid001", "activity-1", "noSuchActiv"), Set.of("Collector", "collector", "nobody-here"));
    }

    /**
     * An unmapped value whose field is known to be a username is published as the marker, never as its login text; one
     * whose field is of another type, and one at a path no version defines, of no known type, are published as stored.
     */
    @Test
    void anUnmappedValueOfAUsernameFieldIsTheMarkerAndOthersAreAsStored() {
        assertThat(ReferenceValues.publishedUnmapped(new UnmappedValue("main.old_user", json("\"collector\""),
            UnmappedReason.FIELD_ALREADY_HAS_VALUE, ValueType.Username)))
            .as("a second value of a username field").isEqualTo(json("\"LOGIN_WITHHELD\""));
        assertThat(ReferenceValues.publishedUnmapped(new UnmappedValue("gone", json("{\"login\": \"collector\"}"),
            UnmappedReason.FIELD_WITHOUT_ID, ValueType.Username)))
            .as("a username field whose data element is gone, of any shape").isEqualTo(json("\"LOGIN_WITHHELD\""));
        assertThat(ReferenceValues.publishedUnmapped(new UnmappedValue("main.old_name", json("\"a\""),
            UnmappedReason.FIELD_ALREADY_HAS_VALUE, ValueType.Text)))
            .as("a field of another type").isEqualTo(json("\"a\""));
        assertThat(ReferenceValues.publishedUnmapped(new UnmappedValue("loose", json("\"collector\""),
            UnmappedReason.PATH_NOT_IN_FORM)))
            .as("a path no version defines: no known type, as stored").isEqualTo(json("\"collector\""));
    }

    /**
     * An empty text is no answer, not a broken reference: in every reference type, and as a multi-select's element, it
     * is published as no value, never looked up, and not counted.
     */
    @Test
    void anEmptyTextIsNoAnswer() {
        List<FieldValue> top = List.of(value("choice", "\"\"", "v2"), value("choices", "[\"\", \"m1\"]", "v2"),
            value("team", "\"\"", "v2"), value("place", "\"\"", "v2"), value("entry", "\"\"", "v2"),
            value("activity", "\"\"", "v2"), value("user", "\"\"", "v2"), value("entity", "\"\"", "v2"),
            value("text", "\"\"", "v2"));
        NormalizedRow onlyEmpty = row("r1", value("choices", "[\"\"]", "v2"));
        NormalizedSubmission normalized = new NormalizedSubmission("s", "form", "v2", top, List.of(),
            List.of(onlyEmpty), Map.of());
        Lookup lookup = new Lookup();

        ReferenceValues references = ReferenceValues.of(normalized, FORM, lookup);

        ReferenceValues.Container published = references.publish(top);
        assertThat(published.fieldValues()).as("a text field's empty text is a value as stored")
            .isEqualTo(json("{\"choices\": [\"opt-m1\"], \"text\": \"\"}"));
        assertThat(published.unresolvedValues()).isNull();
        assertThat(published.unresolved()).isZero();
        ReferenceValues.Container inRow = references.publish(onlyEmpty.values());
        assertThat(inRow.fieldValues()).as("a multi-select of empty texts is an empty one")
            .isEqualTo(json("{\"choices\": []}"));
        assertThat(inRow.unresolvedValues()).isNull();
        assertThat(lookup.calls).as("no empty text is looked up").isEmpty();
    }

    /**
     * A multi-select's element by code, else by translated label, else by code ignoring case and surrounding spaces: a
     * label wins over another option's code written in another case. Each option id is published once, in the order of
     * its first element: "yes", " YES " and "oui" are one selection.
     */
    @Test
    void aMultiSelectElementNamesAnOptionByCodeThenLabelThenCodeIgnoringCase() {
        FormDefinition form = FormDefinition.of("form", List.of(new FormVersionDefinition("v1", 1, List.of(),
                List.of(field("choices", ValueType.SelectMulti, "set")))),
            List.of(new OptionSetDefinition("set", List.of(option("opt-yes", "yes", "Oui"),
                option("opt-no", "no", "Non"), option("opt-both", "both", "YES!"), option("opt-odd", "odd", "No")))));
        FieldValue stored = new FieldValue("choices", null, "choices",
            json("[\"yes\", \" YES \", \"oui\", \"no\", \"NO\", \"Yes!\", \"none\"]"), ValueType.SelectMulti,
            null, "v1", true);
        NormalizedSubmission normalized = new NormalizedSubmission("s", "form", "v1", List.of(stored), List.of(),
            List.of(), Map.of());

        ReferenceValues.Container published = ReferenceValues.of(normalized, form, new Lookup())
            .publish(List.of(stored));

        assertThat(published.fieldValues())
            .as("opt-yes once for three elements; \"NO\" is opt-odd's label before opt-no's code in another case")
            .isEqualTo(json("{\"choices\": [\"opt-yes\", \"opt-no\", \"opt-odd\", \"opt-both\"]}"));
        assertThat(published.unresolvedValues()).isEqualTo(json("{\"choices\": [\"none\"]}"));
    }

    @Test
    void aSingleSelectResolvesByThePinnedVersionsSetBeforeAnotherVersions() {
        FormDefinition form = FormDefinition.of("form", List.of(
                new FormVersionDefinition("v1", 1, List.of(), List.of(field("choice", ValueType.SelectOne, "old"))),
                new FormVersionDefinition("v2", 2, List.of(), List.of(field("choice", ValueType.SelectOne, "new")))),
            List.of(new OptionSetDefinition("old", List.of(option("in-old", "same"))),
                new OptionSetDefinition("new", List.of(option("in-new", "same")))));
        FieldValue pinnedToOne = new FieldValue("choice", null, "choice", json("\"same\""), ValueType.SelectOne, null,
            "v1", true);
        NormalizedSubmission onVersionOne = new NormalizedSubmission("s", "form", "v1", List.of(pinnedToOne),
            List.of(), List.of(), Map.of());

        assertThat(ReferenceValues.of(onVersionOne, form, new Lookup()).publish(List.of(pinnedToOne)).fieldValues())
            .as("the pinned version's set first, though version 2 is newer")
            .isEqualTo(json("{\"choice\": \"in-old\"}"));
    }

    /**
     * A code the pinned version's set lacks is looked for in the field's sets of the form's other versions, newest
     * first (D5b: 168 single-select values are another version's codes).
     */
    @Test
    void aSingleSelectChecksTheOtherVersionsNewestFirst() {
        FormDefinition form = FormDefinition.of("form", List.of(
                new FormVersionDefinition("v1", 1, List.of(), List.of(field("choice", ValueType.SelectOne, "s1"))),
                new FormVersionDefinition("v3", 3, List.of(), List.of(field("choice", ValueType.SelectOne, "s3"))),
                new FormVersionDefinition("v2", 2, List.of(), List.of(field("choice", ValueType.SelectOne, "s2")))),
            List.of(new OptionSetDefinition("s1", List.of(option("in-v1", "c"))),
                new OptionSetDefinition("s2", List.of(option("in-v2", "c"))),
                new OptionSetDefinition("s3", List.of(option("in-v3", "other")))));
        FieldValue onVersionThree = new FieldValue("choice", null, "choice", json("\"c\""), ValueType.SelectOne, null,
            "v3", true);
        NormalizedSubmission normalized = new NormalizedSubmission("s", "form", "v3", List.of(onVersionThree),
            List.of(), List.of(), Map.of());

        assertThat(ReferenceValues.of(normalized, form, new Lookup()).publish(List.of(onVersionThree)).fieldValues())
            .as("version 2's set, the newest after the pinned one that has the code")
            .isEqualTo(json("{\"choice\": \"in-v2\"}"));
    }

    /**
     * When the pinned version does not place a multi-select, its elements are looked for in the set of the version
     * that resolved the value, not in the newest version's.
     */
    @Test
    void aMultiSelectFallsBackToTheResolvingVersionsSet() {
        FormDefinition form = FormDefinition.of("form", List.of(
                new FormVersionDefinition("v1", 1, List.of(),
                    List.of(field("choices", ValueType.SelectMulti, "multi-old"))),
                new FormVersionDefinition("v2", 2, List.of(), List.of(field("text", ValueType.Text, null))),
                new FormVersionDefinition("v3", 3, List.of(),
                    List.of(field("choices", ValueType.SelectMulti, "multi-new")))),
            List.of(new OptionSetDefinition("multi-old", List.of(option("in-old", "m"))),
                new OptionSetDefinition("multi-new", List.of(option("in-new", "m")))));
        FieldValue resolvedByVersionOne = new FieldValue("choices", null, "choices", json("[\"m\"]"),
            ValueType.SelectMulti, null, "v1", false);
        NormalizedSubmission onVersionTwo = new NormalizedSubmission("s", "form", "v2", List.of(resolvedByVersionOne),
            List.of(), List.of(), Map.of());

        assertThat(ReferenceValues.of(onVersionTwo, form, new Lookup()).publish(List.of(resolvedByVersionOne))
            .fieldValues())
            .as("version 1 resolved the value; version 3 is newer but did not")
            .isEqualTo(json("{\"choices\": [\"in-old\"]}"));
    }

    @Test
    void twoValuesForOneFieldInOneContainerAreRefused() {
        List<FieldValue> twice = List.of(value("text", "\"a\"", "v2"), value("text", "\"b\"", "v2"));
        NormalizedSubmission normalized = new NormalizedSubmission("s", "form", "v2", List.of(), List.of(), List.of(),
            Map.of());

        assertThatThrownBy(() -> ReferenceValues.of(normalized, FORM, new Lookup()).publish(twice))
            .isInstanceOf(IllegalStateException.class);
    }
}
