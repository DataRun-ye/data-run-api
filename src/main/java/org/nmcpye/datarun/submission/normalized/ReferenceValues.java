package org.nmcpye.datarun.submission.normalized;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.nmcpye.datarun.datatemplateelement.enumeration.ValueType;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * A submission's reference values as the feed publishes them (contract 4, revised 2026-11-27): a stored value that
 * names an option, a team, an org unit or a list entry, published as that row's id. DataRun owns those references, so
 * a reader reads ids, never codes, labels or uids (owner N37). The submission normalizer keeps values as stored; this
 * step, after it, publishes them.
 *
 * <ul>
 *   <li>{@code SelectOne}: a code of the field's option set in the submission's pinned version, else of the field's
 *       sets in the form's other versions, newest first;</li>
 *   <li>{@code SelectMulti}: each element by code, else by name or name translation, else by code ignoring case and
 *       surrounding spaces, in the field's set: the pinned version's, or the set of the version that resolved the value
 *       when the pinned version does not place the field ({@link OptionSetDefinition}). Each option id is published
 *       once, in the order of its first element: one option written as its code, its code in another case and its
 *       name is one selection;</li>
 *   <li>{@code Team}, {@code OrganisationUnit}, {@code Activity}, and {@code Reference} (a list entry): a uid or an
 *       id, through the caller's {@link Lookup};</li>
 *   <li>{@code Username}: the user's id: exactly that login, else the one login matching it ignoring case. A value
 *       that names no user, whatever its shape, is kept apart as the marker {@value #LOGIN_WITHHELD}, and so is an
 *       unmapped value whose field is a {@code Username} ({@link #publishedUnmapped}), so no login text a
 *       {@code Username} field holds is published. A value at a path no form version defines has no known type, and
 *       is kept as stored;</li>
 *   <li>{@code Entity}: no target is defined, so every value is kept apart, never published as an id.</li>
 * </ul>
 * <p>Other types are published as stored.</p>
 *
 * <p><b>An empty text is no answer,</b> not a broken reference: a reference value, or a multi-select's element, that
 * is the empty text is published as no value, is never looked up, and counts as nothing.</p>
 *
 * <p><b>Nothing else is dropped.</b> What names nothing is kept whole, apart, as an unresolved value under its field
 * id: a single value whole, one of another shape included; a multi-select's elements that name nothing, in stored
 * order, while its resolved ids stay in the field values (an empty multi-select stays empty there). Each value with
 * anything kept apart counts once as {@link NormalizationFlag#REFERENCE_UNRESOLVED}.</p>
 */
public final class ReferenceValues {

    /**
     * The ids that stored texts name, by kind: an entry for each text that names a row, none for a text that names
     * nothing. A uid and an id are each unique in their table, so a text names at most one row each way; a text that
     * were one row's uid and another row's id would map to either, unchecked. A login names one user or none: exactly,
     * else the one login matching it ignoring case.
     */
    public interface Lookup {

        /** The teams these texts name, by uid or by id. */
        Map<String, String> teamIds(Set<String> stored);

        /** The org units these texts name, by uid or by id. */
        Map<String, String> orgUnitIds(Set<String> stored);

        /** The list entries these texts name, by uid or by id. */
        Map<String, String> listEntryIds(Set<String> stored);

        /** The activities these texts name, by uid or by id. */
        Map<String, String> activityIds(Set<String> stored);

        /** The users these logins name: exactly, else the one login matching ignoring case. */
        Map<String, String> userIds(Set<String> logins);
    }

    /**
     * One container's values as published: the submission's top-level values, or one row's.
     *
     * @param fieldValues      the values by field id, references as ids
     * @param unresolvedValues what names nothing, whole, by field id; {@code null} when everything resolved
     * @param unresolved       how many values have something kept apart
     */
    public record Container(ObjectNode fieldValues, ObjectNode unresolvedValues, int unresolved) {
    }

    /** How one value is published: its part in the field values and its part kept apart, either {@code null}. */
    private record Published(JsonNode resolved, JsonNode unresolved) {
    }

    /** What an unresolved {@code Username} value is kept apart as, in place of its text, which is a login. */
    public static final String LOGIN_WITHHELD = "LOGIN_WITHHELD";

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private final FormDefinition form;
    private final String pinnedVersionId;
    private final Map<String, String> teams;
    private final Map<String, String> orgUnits;
    private final Map<String, String> listEntries;
    private final Map<String, String> activities;
    private final Map<String, String> users;
    private final Map<String, List<OptionSetDefinition>> setsByField = new HashMap<>();

    private ReferenceValues(FormDefinition form, String pinnedVersionId, Map<ValueType, Map<String, String>> ids) {
        this.form = form;
        this.pinnedVersionId = pinnedVersionId;
        this.teams = ids.getOrDefault(ValueType.Team, Map.of());
        this.orgUnits = ids.getOrDefault(ValueType.OrganisationUnit, Map.of());
        this.listEntries = ids.getOrDefault(ValueType.Reference, Map.of());
        this.activities = ids.getOrDefault(ValueType.Activity, Map.of());
        this.users = ids.getOrDefault(ValueType.Username, Map.of());
    }

    /** The value types whose values name something: options, rows of DataRun's tables, users and entities. */
    private static final Set<ValueType> REFERENCES = EnumSet.of(ValueType.SelectOne, ValueType.SelectMulti,
        ValueType.Team, ValueType.OrganisationUnit, ValueType.Reference, ValueType.Activity, ValueType.Username,
        ValueType.Entity);

    /** The value types whose texts the caller's {@link Lookup} turns into ids. */
    private static final Set<ValueType> LOOKED_UP = Set.of(ValueType.Team, ValueType.OrganisationUnit,
        ValueType.Reference, ValueType.Activity, ValueType.Username);

    /**
     * The reference values of this normalized submission, the texts of each looked-up kind (teams, org units, list
     * entries, activities, users) looked up at once.
     *
     * @param form the definition it was normalized against, with its option sets
     */
    public static ReferenceValues of(NormalizedSubmission normalized, FormDefinition form, Lookup lookup) {
        Map<ValueType, Set<String>> stored = new HashMap<>();
        List<FieldValue> values = new ArrayList<>(normalized.values());
        normalized.rows().forEach(row -> values.addAll(row.values()));
        for (FieldValue value : values) {
            if (value.valueType() != null && LOOKED_UP.contains(value.valueType()) && value.value().isTextual()
                && !isEmptyText(value.value())) {
                stored.computeIfAbsent(value.valueType(), t -> new HashSet<>()).add(value.value().textValue());
            }
        }
        Map<ValueType, Map<String, String>> ids = new HashMap<>();
        ids.put(ValueType.Team, lookUp(stored.get(ValueType.Team), lookup::teamIds));
        ids.put(ValueType.OrganisationUnit, lookUp(stored.get(ValueType.OrganisationUnit), lookup::orgUnitIds));
        ids.put(ValueType.Reference, lookUp(stored.get(ValueType.Reference), lookup::listEntryIds));
        ids.put(ValueType.Activity, lookUp(stored.get(ValueType.Activity), lookup::activityIds));
        ids.put(ValueType.Username, lookUp(stored.get(ValueType.Username), lookup::userIds));
        return new ReferenceValues(form, normalized.formVersionId(), ids);
    }

    private static Map<String, String> lookUp(Set<String> stored, Function<Set<String>, Map<String, String>> lookup) {
        return stored == null || stored.isEmpty() ? Map.of() : lookup.apply(Set.copyOf(stored));
    }

    /** One container's values as published; its normalizer gives each field at most one value. */
    public Container publish(List<FieldValue> values) {
        ObjectNode resolved = NODES.objectNode();
        ObjectNode unresolved = null;
        int kept = 0;
        Set<String> fields = new HashSet<>();
        for (FieldValue value : values) {
            if (!fields.add(value.fieldId())) {
                throw new IllegalStateException("two values for one field in one container");
            }
            Published published = publish(value);
            if (published.resolved() != null) {
                resolved.set(value.fieldId(), published.resolved());
            }
            if (published.unresolved() != null) {
                if (unresolved == null) {
                    unresolved = NODES.objectNode();
                }
                unresolved.set(value.fieldId(), published.unresolved());
                kept++;
            }
        }
        return new Container(resolved, unresolved, kept);
    }

    private Published publish(FieldValue value) {
        ValueType type = value.valueType();
        JsonNode stored = value.value();
        if (type == null) {
            return new Published(stored, null);
        }
        if (REFERENCES.contains(type) && isEmptyText(stored)) {
            return new Published(null, null);
        }
        return switch (type) {
            case SelectOne -> one(stored, code -> codeInSets(code, singleSelectSets(value)));
            case SelectMulti -> multiSelect(stored, multiSelectSet(value));
            case Team -> one(stored, teams::get);
            case OrganisationUnit -> one(stored, orgUnits::get);
            case Reference -> one(stored, listEntries::get);
            case Activity -> one(stored, activities::get);
            case Username -> user(stored);
            case Entity -> new Published(null, stored);
            default -> new Published(stored, null);
        };
    }

    /** A single text: its id, or the whole value kept apart when it is no text or names nothing. */
    private static Published one(JsonNode stored, Function<String, String> idOf) {
        String id = stored.isTextual() ? idOf.apply(stored.textValue()) : null;
        return id == null ? new Published(null, stored) : new Published(NODES.textNode(id), null);
    }

    /** A username: the user's id, or the marker kept apart in place of a value that names no user. */
    private Published user(JsonNode stored) {
        Published published = one(stored, users::get);
        return published.unresolved() == null ? published : new Published(null, NODES.textNode(LOGIN_WITHHELD));
    }

    private static String codeInSets(String code, List<OptionSetDefinition> sets) {
        for (OptionSetDefinition set : sets) {
            String id = set.idOfCode(code);
            if (id != null) {
                return id;
            }
        }
        return null;
    }

    private static Published multiSelect(JsonNode stored, OptionSetDefinition set) {
        if (!stored.isArray()) {
            return new Published(null, stored);
        }
        ArrayNode ids = NODES.arrayNode();
        Set<String> selected = new HashSet<>();
        ArrayNode apart = NODES.arrayNode();
        for (JsonNode element : stored) {
            if (isEmptyText(element)) {
                continue;
            }
            String id = null;
            if (element.isTextual() && set != null) {
                id = set.idOfCode(element.textValue());
                if (id == null) {
                    id = set.idOfLabel(element.textValue());
                }
                if (id == null) {
                    id = set.idOfCodeIgnoringCase(element.textValue());
                }
            }
            if (id == null) {
                apart.add(element);
            } else if (selected.add(id)) {
                ids.add(id);
            }
        }
        boolean resolvedSome = !ids.isEmpty() || apart.isEmpty();
        return new Published(resolvedSome ? ids : null, apart.isEmpty() ? null : apart);
    }

    /**
     * An unmapped value as the feed publishes it: whole, as stored, except one whose field is known to be a
     * {@code Username} (its row already has a value for that field, or its data element no longer exists), which is
     * the marker {@value #LOGIN_WITHHELD} in place of its login text. A value at a path no form version defines has no
     * known type, and is published as stored.
     */
    public static JsonNode publishedUnmapped(UnmappedValue value) {
        return value.valueType() == ValueType.Username ? NODES.textNode(LOGIN_WITHHELD) : value.value();
    }

    /** Whether a stored value is the empty text: no answer, in a reference field. */
    private static boolean isEmptyText(JsonNode stored) {
        return stored.isTextual() && stored.textValue().isEmpty();
    }

    /** The field's option sets for a single-select: the pinned version's, then the other versions', newest first. */
    private List<OptionSetDefinition> singleSelectSets(FieldValue value) {
        return setsByField.computeIfAbsent(value.fieldId(), field -> {
            Set<String> ids = new LinkedHashSet<>();
            pinned().ifPresent(pinned -> ids.addAll(setIds(pinned, field)));
            for (FormVersionDefinition version : form.versions()) {
                ids.addAll(setIds(version, field));
            }
            return ids.stream().map(form::optionSet).filter(Objects::nonNull).toList();
        });
    }

    /** The field's option set for a multi-select: the pinned version's, else the resolving version's; or none. */
    private OptionSetDefinition multiSelectSet(FieldValue value) {
        List<String> ids = pinned().map(pinned -> setIds(pinned, value.fieldId()))
            .filter(found -> !found.isEmpty())
            .orElseGet(() -> form.versionById(value.formVersionId()).map(version -> setIds(version, value.fieldId()))
                .orElse(List.of()));
        return ids.isEmpty() ? null : form.optionSet(ids.get(0));
    }

    /** The pinned version, when the submission names one the form still stores. */
    private Optional<FormVersionDefinition> pinned() {
        return pinnedVersionId == null ? Optional.empty() : form.versionById(pinnedVersionId);
    }

    private static List<String> setIds(FormVersionDefinition version, String fieldId) {
        return version.fields().stream()
            .filter(field -> fieldId.equals(field.id()) && field.optionSetId() != null)
            .map(FieldDefinition::optionSetId)
            .toList();
    }
}
