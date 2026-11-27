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
            field("text", ValueType.Text, null),
            field("count", ValueType.Integer, null),
            field("untyped", null, null)))),
        List.of(
            new OptionSetDefinition("set-new", List.of(option("opt-a", "a"))),
            new OptionSetDefinition("set-old", List.of(option("opt-x", "x"))),
            new OptionSetDefinition("set-multi", List.of(option("opt-m1", "m1", "Alpha", "ألفا"),
                option("opt-m2", "m2", "Beta")))));

    /** A lookup that knows one team (by uid and by id), one org unit and one list entry, and counts its calls. */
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
            value("entry", "\"noSuchEntry\"", "v2"), value("place", "\"\"", "v2"));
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
        assertThat(inThird.unresolvedValues()).as("values of another shape, and empty ones, kept whole")
            .isEqualTo(json("{\"choice\": 5, \"choices\": \"m1\", \"entry\": \"noSuchEntry\", \"place\": \"\"}"));
        assertThat(inThird.unresolved()).isEqualTo(4);

        assertThat(lookup.calls).as("each kind looked up once, for the whole submission").containsExactly(
            Set.of("fpTeam00001", "team-1", "noSuchTeam1"), Set.of("ou-1", ""), Set.of("entryUid001", "noSuchEntry"));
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

    @Test
    void twoValuesForOneFieldInOneContainerAreRefused() {
        List<FieldValue> twice = List.of(value("text", "\"a\"", "v2"), value("text", "\"b\"", "v2"));
        NormalizedSubmission normalized = new NormalizedSubmission("s", "form", "v2", List.of(), List.of(), List.of(),
            Map.of());

        assertThatThrownBy(() -> ReferenceValues.of(normalized, FORM, new Lookup()).publish(twice))
            .isInstanceOf(IllegalStateException.class);
    }
}
