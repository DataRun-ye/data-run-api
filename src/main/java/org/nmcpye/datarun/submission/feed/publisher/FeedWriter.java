package org.nmcpye.datarun.submission.feed.publisher;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.nmcpye.datarun.submission.normalized.FormDefinition;
import org.nmcpye.datarun.submission.normalized.NormalizationFlag;
import org.nmcpye.datarun.submission.normalized.NormalizedRow;
import org.nmcpye.datarun.submission.normalized.NormalizedSubmission;
import org.nmcpye.datarun.submission.normalized.ReferenceValues;
import org.nmcpye.datarun.submission.normalized.StoredJson;
import org.nmcpye.datarun.submission.normalized.StoredSubmission;
import org.nmcpye.datarun.submission.normalized.SubmissionNormalizer;
import org.nmcpye.datarun.submission.normalized.UnmappedValue;
import org.nmcpye.datarun.submission.normalized.jdbc.FormDefinitionJdbcReader;
import org.nmcpye.datarun.submission.normalized.jdbc.Placement;
import org.nmcpye.datarun.submission.normalized.jdbc.PlacementJdbcResolver;
import org.nmcpye.datarun.submission.normalized.jdbc.ReferenceEntryJdbcResolver;
import org.nmcpye.datarun.submission.normalized.jdbc.StoredSubmissionJdbcReader;
import org.nmcpye.datarun.submission.normalized.jdbc.StoredSubmissionJdbcReader.Head;
import org.nmcpye.datarun.submission.normalized.jdbc.UserJdbcResolver;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Writes submissions' current records from their heads (contract 2, 3, 8 and 9), inside the caller's transaction,
 * which holds the feed's lock: the caller takes {@link FeedLock} first, then this reads each head and the version the
 * feed holds, so positions taken here commit in position order.
 *
 * <p><b>The head</b> is the submission's newest revision in the journal, read through the stored-submission read seam
 * ({@link StoredSubmissionJdbcReader}) with what a revision leaves out and its placement as ids; the feed's own table
 * gives the version it holds. A head at or below the version the feed holds is skipped: versions never go backwards.
 * A republication writes the held version again, with new positions, and skips a submission whose held version is
 * newer than its head.</p>
 *
 * <p><b>The records:</b> the submission's record is rewritten with a new position; a row record only when it is new or
 * changed (or always, for a republication), keeping its last {@code changed_in_version} when only its position moves;
 * a row the head no longer has is rewritten as a deleted record. A deleted submission's rows are all deleted records,
 * keeping their last values; a restore makes the head's rows live again. Positions come from {@code feed.position_seq}.
 * Values are the submission normalizer's ({@link SubmissionNormalizer}), never failing on data, with reference values
 * published as ids ({@link ReferenceValues}): an option, a team, an org unit, an activity, a user or a list entry. A
 * reference value that names nothing is kept apart in the container's {@code unresolved_values}: whole, or as a marker
 * for a username; an empty text is no answer and published as no value. The flag counts, the references' included, go
 * to {@code feed_ops.normalization_flags}.</p>
 *
 * <p>A publication also removes the submission's pending change, dead or not, since the feed then holds its head, and
 * moves {@code feed.freshness} forward (last position, last published, newest change). A split partner's head
 * ({@link SplitPartners}) is published with the submission's, in the same savepoint.</p>
 *
 * <p><b>Placement</b> follows decision A3 ({@link Placement}): the activity, required; the subject, today the org
 * unit; the assignment the work was done under, and that assignment's team, read now. Only an activity that resolves to
 * nothing makes the head unpublishable. <b>The creator</b> is the user who first sent the submission, by the user id
 * the submission stores; no editor or command is written.</p>
 *
 * <p>What makes a head unpublishable throws {@link FeedFailure} with its reason code: no head, a form or an activity
 * uid that names nothing. Database errors propagate. Either way the caller rolls back to its savepoint.</p>
 */
final class FeedWriter {

    enum Outcome {
        /** The head was written. */
        PUBLISHED,
        /** The feed already holds the head, or a newer version: nothing was written. */
        SKIPPED
    }

    /**
     * What one publication did.
     *
     * @param outcome written or skipped
     * @param version the head's version
     * @param flags   the normalizer's flag counts of the written record; empty when skipped
     */
    record Result(Outcome outcome, long version, Map<NormalizationFlag, Integer> flags) {
    }

    private static final String HELD = "SELECT version FROM feed.submission WHERE id = :submissionId";

    /** The submission's record, its gone rows and its new or changed rows, in one statement. */
    private static final String WRITE_RECORDS = """
        WITH head_rows AS (
            SELECT h.*
            FROM jsonb_to_recordset(CAST(:rows AS jsonb)) AS h(ord integer, id text, id_origin text,
                                                               parent_row_id text, section_id text,
                                                               row_index integer, field_values jsonb,
                                                               unmapped_values jsonb, unresolved_values jsonb)
        ),
        written_submission AS (
            INSERT INTO feed.submission AS f (position, version, created_at, entered_start_at, entered_end_at,
                                              changed_at, published_at, deleted, id, form_id, form_version_id,
                                              activity_id, subject_type, subject_id, assignment_id, team_id,
                                              created_by_user_id, field_values, unmapped_values, unresolved_values)
            VALUES (nextval('feed.position_seq'), :version, :createdAt, :enteredStartAt, :enteredEndAt, :changedAt,
                    now(), :deleted, :submissionId, :formId, :formVersionId, :activityId, :subjectType, :subjectId,
                    :assignmentId, :teamId, :createdByUserId, CAST(:fieldValues AS jsonb),
                    CAST(:unmappedValues AS jsonb), CAST(:unresolvedValues AS jsonb))
            ON CONFLICT (id) DO UPDATE SET
                position = excluded.position, version = excluded.version, created_at = excluded.created_at,
                entered_start_at = excluded.entered_start_at, entered_end_at = excluded.entered_end_at,
                changed_at = excluded.changed_at, published_at = excluded.published_at, deleted = excluded.deleted,
                form_id = excluded.form_id, form_version_id = excluded.form_version_id,
                activity_id = excluded.activity_id, subject_type = excluded.subject_type,
                subject_id = excluded.subject_id, assignment_id = excluded.assignment_id, team_id = excluded.team_id,
                created_by_user_id = excluded.created_by_user_id, field_values = excluded.field_values,
                unmapped_values = excluded.unmapped_values, unresolved_values = excluded.unresolved_values
            RETURNING 1
        ),
        gone AS (
            UPDATE feed.submission_row f
            SET position = nextval('feed.position_seq'), published_at = now(),
                changed_in_version = CASE WHEN f.deleted THEN f.changed_in_version ELSE :version END,
                deleted = true
            WHERE f.submission_id = :submissionId
              AND (NOT f.deleted OR :republish)
              AND NOT EXISTS (SELECT 1 FROM head_rows h WHERE h.id = f.id)
            RETURNING 1
        ),
        written_rows AS (
            INSERT INTO feed.submission_row AS f (position, changed_in_version, published_at, row_index, deleted,
                                                  submission_id, id, id_origin, parent_row_id, section_id,
                                                  field_values, unmapped_values, unresolved_values)
            SELECT nextval('feed.position_seq'), :version, now(), c.row_index, :deleted, :submissionId, c.id,
                   c.id_origin, c.parent_row_id, c.section_id, c.field_values, c.unmapped_values, c.unresolved_values
            FROM (SELECT h.*
                  FROM head_rows h
                  LEFT JOIN feed.submission_row x ON x.submission_id = :submissionId AND x.id = h.id
                  WHERE x.id IS NULL OR :republish
                     OR (x.deleted, x.id_origin, x.parent_row_id, x.section_id, x.row_index, x.field_values::text,
                         x.unmapped_values::text, x.unresolved_values::text)
                        IS DISTINCT FROM
                        (:deleted, h.id_origin, h.parent_row_id, h.section_id, h.row_index, h.field_values::text,
                         h.unmapped_values::text, h.unresolved_values::text)
                  ORDER BY h.ord) c
            ON CONFLICT (submission_id, id) DO UPDATE SET
                position = excluded.position, published_at = excluded.published_at,
                changed_in_version = CASE
                    WHEN (f.deleted, f.id_origin, f.parent_row_id, f.section_id, f.row_index, f.field_values::text,
                          f.unmapped_values::text, f.unresolved_values::text)
                         IS NOT DISTINCT FROM
                         (excluded.deleted, excluded.id_origin, excluded.parent_row_id, excluded.section_id,
                          excluded.row_index, excluded.field_values::text, excluded.unmapped_values::text,
                          excluded.unresolved_values::text)
                    THEN f.changed_in_version ELSE excluded.changed_in_version END,
                row_index = excluded.row_index, deleted = excluded.deleted, id_origin = excluded.id_origin,
                parent_row_id = excluded.parent_row_id, section_id = excluded.section_id,
                field_values = excluded.field_values, unmapped_values = excluded.unmapped_values,
                unresolved_values = excluded.unresolved_values
            RETURNING 1
        )
        SELECT (SELECT count(*) FROM written_submission) + (SELECT count(*) FROM gone)
               + (SELECT count(*) FROM written_rows)""";

    /**
     * When the submission's pending change was last recorded, if it has one, read before the head: the publication
     * resolves only that recording, which the head it reads covers.
     */
    private static final String PENDING_SEEN = """
        SELECT last_failed_at FROM feed_ops.pending WHERE submission_id = :submissionId""";

    /** The pending change resolved, the flag counts of the written record, and freshness moved forward. */
    private static final String BOOKKEEPING = """
        WITH resolved AS (
            DELETE FROM feed_ops.pending
            WHERE submission_id = :submissionId AND last_failed_at = CAST(:pendingSeen AS timestamptz)
            RETURNING 1
        ),
        unflagged AS (
            DELETE FROM feed_ops.normalization_flags
            WHERE submission_id = :submissionId AND CAST(:flags AS jsonb) IS NULL
            RETURNING 1
        ),
        flagged AS (
            INSERT INTO feed_ops.normalization_flags (submission_id, version, flags)
            SELECT :submissionId, :version, CAST(:flags AS jsonb) WHERE CAST(:flags AS jsonb) IS NOT NULL
            ON CONFLICT (submission_id) DO UPDATE SET version = excluded.version, flags = excluded.flags
            RETURNING 1
        )
        INSERT INTO feed.freshness AS f (feed, last_position, last_published_at, last_changed_at, backlog, pending,
                                         dead, checked_at)
        VALUES ('submissions', currval('feed.position_seq'), now(), :changedAt, 0, 0, 0, now())
        ON CONFLICT (feed) DO UPDATE SET
            last_position = greatest(f.last_position, excluded.last_position),
            last_published_at = excluded.last_published_at,
            last_changed_at = greatest(f.last_changed_at, excluded.last_changed_at),
            checked_at = excluded.checked_at""";

    private static final String RESOLVE = """
        DELETE FROM feed_ops.pending
        WHERE submission_id = :submissionId AND last_failed_at = CAST(:pendingSeen AS timestamptz)""";

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private final FormDefinitions definitions;
    private final ObjectMapper objectMapper;
    private final SplitPartners partners;

    FeedWriter(FormDefinitions definitions, ObjectMapper objectMapper, SplitPartners partners) {
        this.definitions = definitions;
        this.objectMapper = objectMapper;
        this.partners = partners;
    }

    /**
     * Publishes the submission's head, then its split partners' heads.
     *
     * @param republish write the held version again with new positions (a republication)
     * @return what was done for the submission itself
     * @throws FeedFailure when a head cannot be published
     */
    Result publish(FeedStatements statements, String submissionId, boolean republish) {
        Result result = publishOne(statements, submissionId, republish);
        for (String partner : partners.of(submissionId, result.version())) {
            if (!partner.equals(submissionId)) {
                publishOne(statements, partner, republish);
            }
        }
        return result;
    }

    private Result publishOne(FeedStatements statements, String submissionId, boolean republish) {
        NamedParameterJdbcTemplate jdbc = statements.named();
        // Before the head: a pending change recorded after this read (by a change whose feed part could not take the
        // lock) may be newer than the head read next, so it stays for its retry.
        List<OffsetDateTime> seen = jdbc.queryForList(PENDING_SEEN, Map.of("submissionId", submissionId),
            OffsetDateTime.class);
        MapSqlParameterSource pending = new MapSqlParameterSource()
            .addValue("submissionId", submissionId)
            .addValue("pendingSeen", seen.isEmpty() ? null : seen.get(0), Types.TIMESTAMP_WITH_TIMEZONE);
        Head head = new StoredSubmissionJdbcReader(jdbc, objectMapper).head(submissionId)
            .orElseThrow(() -> new FeedFailure(FeedFailure.HEAD_MISSING));
        List<Long> held = jdbc.queryForList(HELD, Map.of("submissionId", submissionId), Long.class);
        Long heldVersion = held.isEmpty() ? null : held.get(0);
        if (heldVersion != null && (heldVersion > head.version() || (heldVersion == head.version() && !republish))) {
            jdbc.update(RESOLVE, pending);
            return new Result(Outcome.SKIPPED, head.version(), Map.of());
        }
        StoredSubmission stored = head.submission();
        if (stored.formId() == null) {
            throw new FeedFailure(FeedFailure.FORM_UNRESOLVED);
        }
        Placement placement = head.placement();
        if (!placement.publishable()) {
            throw new FeedFailure(FeedFailure.PLACEMENT_UNRESOLVED);
        }
        FormDefinition form = definitions.forHead(new FormDefinitionJdbcReader(jdbc, objectMapper), stored.formId(),
            stored.formVersionId());
        NormalizedSubmission normalized = SubmissionNormalizer.normalize(stored, form);
        ReferenceValues references = ReferenceValues.of(normalized, form, lookup(jdbc));
        ReferenceValues.Container top = references.publish(normalized.values());
        int[] unresolved = {top.unresolved()};
        ArrayNode rows = rows(normalized.rows(), references, unresolved);
        Map<NormalizationFlag, Integer> flags = new EnumMap<>(NormalizationFlag.class);
        flags.putAll(normalized.flags());
        if (unresolved[0] > 0) {
            flags.put(NormalizationFlag.REFERENCE_UNRESOLVED, unresolved[0]);
        }

        jdbc.queryForObject(WRITE_RECORDS, new MapSqlParameterSource()
            .addValue("submissionId", submissionId)
            .addValue("version", head.version())
            .addValue("republish", republish)
            .addValue("deleted", head.deleted())
            .addValue("createdAt", head.createdAt(), Types.TIMESTAMP_WITH_TIMEZONE)
            .addValue("enteredStartAt", head.enteredStartAt(), Types.TIMESTAMP_WITH_TIMEZONE)
            .addValue("enteredEndAt", head.enteredEndAt(), Types.TIMESTAMP_WITH_TIMEZONE)
            .addValue("changedAt", head.changedAt(), Types.TIMESTAMP_WITH_TIMEZONE)
            .addValue("formId", stored.formId())
            .addValue("formVersionId", stored.formVersionId(), Types.VARCHAR)
            .addValue("activityId", placement.activityId())
            .addValue("subjectType", placement.subjectType(), Types.VARCHAR)
            .addValue("subjectId", placement.subjectId(), Types.VARCHAR)
            .addValue("assignmentId", placement.assignmentId(), Types.VARCHAR)
            .addValue("teamId", placement.teamId(), Types.VARCHAR)
            .addValue("createdByUserId", head.createdByUserId(), Types.VARCHAR)
            .addValue("fieldValues", StoredJson.write(top.fieldValues()))
            .addValue("unresolvedValues", text(top.unresolvedValues()), Types.VARCHAR)
            .addValue("unmappedValues", text(unmapped(normalized.unmapped(), UnaryOperator.identity())),
                Types.VARCHAR)
            .addValue("rows", StoredJson.write(rows)), Long.class);
        jdbc.update(BOOKKEEPING, pending
            .addValue("version", head.version())
            .addValue("flags", flags(flags), Types.VARCHAR)
            .addValue("changedAt", head.changedAt(), Types.TIMESTAMP_WITH_TIMEZONE));
        return new Result(Outcome.PUBLISHED, head.version(), flags);
    }

    /**
     * What a reference value names, through the seams over the tables that hold it: teams, org units and activities
     * through the placement resolver, list entries and users through their own.
     */
    private static ReferenceValues.Lookup lookup(NamedParameterJdbcTemplate jdbc) {
        PlacementJdbcResolver placements = new PlacementJdbcResolver(jdbc);
        ReferenceEntryJdbcResolver entries = new ReferenceEntryJdbcResolver(jdbc);
        UserJdbcResolver users = new UserJdbcResolver(jdbc);
        return new ReferenceValues.Lookup() {
            @Override
            public Map<String, String> teamIds(Set<String> stored) {
                return placements.teamIds(stored);
            }

            @Override
            public Map<String, String> orgUnitIds(Set<String> stored) {
                return placements.orgUnitIds(stored);
            }

            @Override
            public Map<String, String> listEntryIds(Set<String> stored) {
                return entries.ids(stored);
            }

            @Override
            public Map<String, String> activityIds(Set<String> stored) {
                return placements.activityIds(stored);
            }

            @Override
            public Map<String, String> userIds(Set<String> logins) {
                return users.ids(logins);
            }
        };
    }

    /**
     * One container's unmapped values, keyed by their path in the container, a {@code Username} field's as the marker
     * ({@link ReferenceValues#publishedUnmapped}); {@code null} when it has none.
     */
    private static ObjectNode unmapped(List<UnmappedValue> values, UnaryOperator<String> pathInContainer) {
        if (values.isEmpty()) {
            return null;
        }
        ObjectNode object = NODES.objectNode();
        for (UnmappedValue value : values) {
            String path = pathInContainer.apply(value.path());
            if (object.has(path)) {
                throw new IllegalStateException("two unmapped values at one path in one container");
            }
            object.set(path, ReferenceValues.publishedUnmapped(value));
        }
        return object;
    }

    private static String text(ObjectNode object) {
        return object == null ? null : StoredJson.write(object);
    }

    /** The rows' records as one JSON array, adding to {@code unresolved[0]} the values each row keeps apart. */
    private static ArrayNode rows(List<NormalizedRow> rows, ReferenceValues references, int[] unresolved) {
        ArrayNode array = NODES.arrayNode();
        int ord = 0;
        for (NormalizedRow row : rows) {
            ObjectNode node = array.addObject();
            node.put("ord", ++ord);
            node.put("id", row.id());
            node.put("id_origin", row.idOrigin().name());
            node.put("parent_row_id", row.parentRowId());
            node.put("section_id", row.sectionId());
            node.put("row_index", row.index());
            ReferenceValues.Container values = references.publish(row.values());
            unresolved[0] += values.unresolved();
            node.set("field_values", values.fieldValues());
            ObjectNode unmapped = unmapped(row.unmapped(), row::pathInRow);
            node.set("unmapped_values", unmapped == null ? NODES.nullNode() : unmapped);
            node.set("unresolved_values", values.unresolvedValues() == null ? NODES.nullNode()
                : values.unresolvedValues());
        }
        return array;
    }

    /** The flag counts as JSON text, by flag name; {@code null} when nothing was flagged. */
    private static String flags(Map<NormalizationFlag, Integer> flags) {
        if (flags.isEmpty()) {
            return null;
        }
        ObjectNode object = NODES.objectNode();
        flags.forEach((flag, count) -> object.put(flag.name(), count));
        return StoredJson.write(object);
    }
}
