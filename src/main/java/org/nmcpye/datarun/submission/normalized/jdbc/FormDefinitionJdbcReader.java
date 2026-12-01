package org.nmcpye.datarun.submission.normalized.jdbc;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.nmcpye.datarun.submission.normalized.FormDefinition;
import org.nmcpye.datarun.submission.normalized.FormVersionDefinition;
import org.nmcpye.datarun.submission.normalized.OptionDefinition;
import org.nmcpye.datarun.submission.normalized.OptionSetDefinition;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads form definitions for {@link org.nmcpye.datarun.submission.normalized.SubmissionNormalizer} and for the feed's
 * dictionary: every version of each form as stored, with the stored ids of the data elements and option sets its
 * fields name, and those sets' options, in one read-only statement, so one snapshot. It writes nothing and opens no
 * transaction of its own, so it joins the caller's.
 *
 * <p><b>Change tokens.</b> Each definition comes with a token that changes whenever anything it was built from
 * changes: a version added, rewritten or deleted, or a data element, an option set or an option its fields name
 * changed, deleted or created. {@link #changeTokens} computes the current tokens without reading the definitions, so a
 * caller keeping definitions can tell when to read them again. The token is a SHA-256, over each version's id and row
 * version ({@code xmin}) and those of its data elements, option sets and options; its text has no other meaning.</p>
 */
@Component
public class FormDefinitionJdbcReader {

    /**
     * Per version: its id and row version, then each data element and each option set its fields name, and each
     * option of those sets, with their row versions. {@code f.fields} is the version's stored fields when they are an
     * array ({@link #VERSIONS}).
     */
    private static final String VERSION_MARK = """
        v.id || ':' || v.xmin::text || ':' || coalesce((
            SELECT string_agg(de.id || ':' || de.xmin::text, ',' ORDER BY de.id)
            FROM jsonb_array_elements(f.fields) AS e(field)
            JOIN data_element de ON de.uid = e.field ->> 'id'), '') || ':' || coalesce((
            SELECT string_agg(os.id || ':' || os.xmin::text, ',' ORDER BY os.id)
            FROM jsonb_array_elements(f.fields) AS e(field)
            JOIN option_set os ON os.uid = e.field ->> 'optionSet'), '') || ':' || coalesce((
            SELECT string_agg(ov.id || ':' || ov.xmin::text, ',' ORDER BY ov.id)
            FROM option_set os
            JOIN option_value ov ON ov.option_set_id = os.id
            WHERE os.uid IN (SELECT e.field ->> 'optionSet' FROM jsonb_array_elements(f.fields) AS e(field))), '')""";

    /**
     * Every version of every form, with its stored fields as {@code f.fields} when they are an array: anything else
     * holds no field, and never fails the read.
     */
    private static final String VERSIONS = """
        FROM data_template t
        JOIN data_template_version v ON v.data_template_id = t.id
        CROSS JOIN LATERAL (SELECT CASE WHEN jsonb_typeof(v.fields) = 'array' THEN v.fields END AS fields) f""";

    /** Only the forms named, by id. */
    private static final String NAMED = """

        WHERE t.id IN (:formIds)""";

    private static final String DEFINITIONS = """
        SELECT t.id AS form_id, v.id AS version_id, v.version_number,
               v.sections::text AS sections, v.fields::text AS fields,
               (SELECT coalesce(jsonb_object_agg(de.uid, de.id), '{}'::jsonb)::text
                FROM jsonb_array_elements(f.fields) AS e(field)
                JOIN data_element de ON de.uid = e.field ->> 'id') AS field_ids,
               (SELECT coalesce(jsonb_object_agg(os.uid, os.id), '{}'::jsonb)::text
                FROM jsonb_array_elements(f.fields) AS e(field)
                JOIN option_set os ON os.uid = e.field ->> 'optionSet') AS option_set_ids,
               (SELECT coalesce(jsonb_object_agg(os.id, (
                           SELECT coalesce(jsonb_agg(jsonb_build_object(
                                      'id', ov.id, 'code', ov.code, 'deleted', ov.deleted_at IS NOT NULL,
                                      'labels', (SELECT coalesce(jsonb_agg(l.label ORDER BY l.ord), '[]'::jsonb)
                                                 FROM (SELECT x.label, min(x.ord) AS ord
                                                       FROM (SELECT ov.name AS label, 0 AS ord
                                                             WHERE ov.name IS NOT NULL
                                                             UNION ALL
                                                             SELECT t.translation ->> 'value', t.ord
                                                             FROM jsonb_array_elements(CASE
                                                                 WHEN jsonb_typeof(ov.translations) = 'array'
                                                                 THEN ov.translations END)
                                                                 WITH ORDINALITY AS t(translation, ord)
                                                             WHERE t.translation ->> 'value' IS NOT NULL
                                                               AND lower(t.translation ->> 'property') = 'name') x
                                                       GROUP BY x.label) l))
                                      ORDER BY ov.id), '[]'::jsonb)
                           FROM option_value ov WHERE ov.option_set_id = os.id)), '{}'::jsonb)::text
                FROM option_set os
                WHERE os.uid IN (SELECT e.field ->> 'optionSet' FROM jsonb_array_elements(f.fields) AS e(field)))
                AS options,
               """ + VERSION_MARK + """
         AS version_mark
        """ + VERSIONS;

    private static final String TOKENS = """
        SELECT t.id AS form_id,
               """ + VERSION_MARK + """
         AS version_mark
        """ + VERSIONS;

    /** A form's id and one of its versions' ids, by uid; a form's uid is unique. */
    private static final String IDS = """
        SELECT t.id AS form_id, v.id AS version_id
        FROM data_template t
        LEFT JOIN data_template_version v ON v.uid = :versionUid AND v.data_template_id = t.id
        WHERE t.uid = :formUid""";

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public FormDefinitionJdbcReader(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /**
     * A form's definition as read, and the change token of what it was built from.
     *
     * @param definition  the definition
     * @param changeToken changes whenever a version or a data element it was built from changes
     */
    public record Snapshot(FormDefinition definition, String changeToken) {
    }

    /**
     * The ids of a form and of one of its versions, by their uids.
     *
     * @param formId    the form's id, or {@code null} when its uid names no stored form
     * @param versionId the version's id, or {@code null} when its uid names none of the form's versions
     */
    public record FormIds(String formId, String versionId) {
    }

    /**
     * The ids of the form with this uid and of its version with that uid, read now, unlike the definitions a caller
     * may keep. The edge where the uids a stored submission names (its form, and its pinned version) turn into the ids
     * everything after it keys by; the stored-submission reader calls it once per form and pin it reads.
     *
     * @param versionUid the version's uid, or {@code null}
     */
    public FormIds ids(String formUid, String versionUid) {
        List<FormIds> found = jdbc.query(IDS, new MapSqlParameterSource()
                .addValue("formUid", formUid, Types.VARCHAR)
                .addValue("versionUid", versionUid, Types.VARCHAR),
            (rs, n) -> new FormIds(rs.getString("form_id"), rs.getString("version_id")));
        return found.isEmpty() ? new FormIds(null, null) : found.get(0);
    }

    /** The definition of the form with this id, if it has a stored version. */
    public Optional<Snapshot> read(String formId) {
        return Optional.ofNullable(read(Set.of(formId)).get(formId));
    }

    /**
     * The definitions of every form with a stored version, by form id, in one statement: what the feed's dictionary
     * publishes. As {@link #read(Collection)}, nothing in the stored definitions makes the read fail.
     */
    public Map<String, Snapshot> readAll() {
        return definitions(DEFINITIONS, Map.of());
    }

    /**
     * The definitions of the forms with these ids, by form id. An id that names no form with a stored version has no
     * entry: the caller then normalizes with no definition
     * ({@link org.nmcpye.datarun.submission.normalized.NormalizationFlag#FORM_MISSING}). A stored field whose data
     * element no longer exists is kept without an id, and one whose option set no longer exists without an option set;
     * nothing in the stored definitions makes the read fail. Each definition carries the options of the option sets
     * its fields name, deleted ones included, with their names: the option's own name ({@code option_value.name}) and
     * its translations whose property is {@code name}, in any case, as tall reads them, never a description.
     */
    public Map<String, Snapshot> read(Collection<String> formIds) {
        if (formIds.isEmpty()) {
            return Map.of();
        }
        return definitions(DEFINITIONS + NAMED, Map.of("formIds", Set.copyOf(formIds)));
    }

    private Map<String, Snapshot> definitions(String statement, Map<String, ?> parameters) {
        Map<String, List<FormVersionDefinition>> versions = new HashMap<>();
        Map<String, Map<String, OptionSetDefinition>> optionSets = new HashMap<>();
        Map<String, List<String>> marks = new HashMap<>();
        jdbc.query(statement, parameters, rs -> {
            String formId = rs.getString("form_id");
            marks.computeIfAbsent(formId, form -> new ArrayList<>()).add(rs.getString("version_mark"));
            try {
                JsonNode fieldIds = objectMapper.readTree(rs.getString("field_ids"));
                JsonNode optionSetIds = objectMapper.readTree(rs.getString("option_set_ids"));
                Map<String, OptionSetDefinition> sets = optionSets.computeIfAbsent(formId, form -> new HashMap<>());
                objectMapper.readTree(rs.getString("options")).fields().forEachRemaining(set ->
                    sets.computeIfAbsent(set.getKey(), id -> optionSet(id, set.getValue())));
                versions.computeIfAbsent(formId, form -> new ArrayList<>()).add(FormVersionDefinition.parse(
                    formId,
                    rs.getString("version_id"),
                    rs.getInt("version_number"),
                    objectMapper.readTree(rs.getString("sections")),
                    objectMapper.readTree(rs.getString("fields")),
                    uid -> fieldIds.hasNonNull(uid) ? fieldIds.get(uid).asText() : null,
                    uid -> optionSetIds.hasNonNull(uid) ? optionSetIds.get(uid).asText() : null));
            } catch (JsonProcessingException e) {
                // the columns are jsonb, which always prints as JSON
                throw new IllegalStateException("form version " + rs.getString("version_id")
                    + " holds a definition that is not JSON", e);
            }
        });
        Map<String, Snapshot> forms = new HashMap<>();
        versions.forEach((formId, list) -> forms.put(formId, new Snapshot(
            FormDefinition.of(formId, list, optionSets.getOrDefault(formId, Map.of()).values()),
            token(marks.get(formId)))));
        return Map.copyOf(forms);
    }

    /** One option set as the statement reads it: its options' ids, codes, deleted flags and translated labels. */
    private static OptionSetDefinition optionSet(String id, JsonNode options) {
        List<OptionDefinition> list = new ArrayList<>();
        for (JsonNode option : options) {
            List<String> labels = new ArrayList<>();
            option.path("labels").forEach(label -> labels.add(label.asText()));
            JsonNode code = option.get("code");
            list.add(new OptionDefinition(option.get("id").asText(), code == null || code.isNull() ? null
                : code.asText(), labels, option.path("deleted").asBoolean(false)));
        }
        return new OptionSetDefinition(id, list);
    }

    /**
     * The current change token of each form with these ids, without reading the definitions. A form gets no token
     * when it has no stored version: it does not exist, or every version was deleted. A caller keeping a definition
     * must treat a missing token as a change, and read again: {@link #read} then has no entry for the form either.
     */
    public Map<String, String> changeTokens(Collection<String> formIds) {
        if (formIds.isEmpty()) {
            return Map.of();
        }
        return tokens(TOKENS + NAMED, Map.of("formIds", Set.copyOf(formIds)));
    }

    /**
     * The current change token of every form with a stored version, by form id, without reading the definitions: the
     * tokens of what {@link #readAll} would read now. A form missing from a set of tokens kept earlier was deleted, or
     * lost its last version.
     */
    public Map<String, String> allChangeTokens() {
        return tokens(TOKENS, Map.of());
    }

    private Map<String, String> tokens(String statement, Map<String, ?> parameters) {
        Map<String, List<String>> marks = new HashMap<>();
        jdbc.query(statement, parameters, rs -> {
            marks.computeIfAbsent(rs.getString("form_id"), form -> new ArrayList<>()).add(rs.getString("version_mark"));
        });
        Map<String, String> tokens = new HashMap<>();
        marks.forEach((formId, list) -> tokens.put(formId, token(list)));
        return Map.copyOf(tokens);
    }

    private static String token(List<String> versionMarks) {
        List<String> sorted = new ArrayList<>(versionMarks);
        sorted.sort(null);
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha256.digest(String.join("|", sorted).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
    }
}
