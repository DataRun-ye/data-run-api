package org.nmcpye.datarun.jpa.datasubmission.revision;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The journal's statements: its items as stored, each with its submission's identity record, for
 * {@link ItemShapes} to type. Every read of heads, versions and revisions reads accepted revisions only
 * ({@code item_type = 'REVISION'}).
 *
 * <p><b>The legacy edge.</b> A schema-0 item stores its form version and placement by the uids phones send
 * ({@code journal.submission_revision_metadata()}), and the identity record stores its form by uid
 * ({@code data_submission.template_uid}). These statements turn each into the id of the row it names, by that row's
 * uid, and hand on ids only; a uid that names nothing gives no id. It is a bounded transition: R2 converts every item
 * to schema 1, by id, and the identity record gets its form by id. The phones' own uid for a submission is read only
 * to find its id ({@link #idOfClientUid}).</p>
 *
 * <p>Read-only, in the caller's transaction.</p>
 */
@RequiredArgsConstructor
class ItemReader {

    /** The identity record's columns, of {@code data_submission s} and its form {@code data_template t}. */
    private static final String IDENTITY = """
        s.id AS submission_id, s.serial_number, t.id AS form_id, s.created_date AT TIME ZONE 'UTC' AS created,
        s.created_by_user_id, s.start_entry_time AT TIME ZONE 'UTC' AS row_entered_start,
        s.finished_entry_time AT TIME ZONE 'UTC' AS row_entered_end""";

    /**
     * An item's columns, of {@code journal.submission_revision i}: its envelope, its schema-0 state with the uids it
     * stores turned into ids, and its schema-1 documents, the values apart so that their text is the database's own.
     */
    private static final String ITEM = """
        i.version, i.command, i.recorded_at, i.actor_user_id, i.on_behalf_of_user_id, i.payload_schema,
        i.reason, i.form_data::text AS form_data,
        (SELECT v.id FROM data_template_version v WHERE v.uid = i.metadata ->> 'template_version_uid')
            AS form_version_id,
        (SELECT o.id FROM org_unit o WHERE o.uid = i.metadata ->> 'org_unit_uid') AS org_unit_id,
        (SELECT c.id FROM activity c WHERE c.uid = i.metadata ->> 'activity_uid') AS activity_id,
        (SELECT a.id FROM assignment a WHERE a.uid = i.metadata ->> 'assignment_uid') AS assignment_id,
        i.metadata ->> 'status' AS progress_status,
        coalesce((i.metadata ->> 'deleted')::boolean, false) AS deleted,
        (i.metadata ->> 'last_modified_date')::timestamptz AS state_reached_at,
        (i.payload - 'document')::text AS payload, (i.payload -> 'document')::text AS payload_document,
        i.detail::text AS detail""";

    /**
     * The heads of the submissions named, each the newest accepted revision found by one backward probe of the
     * primary key, with the item its entered times come from: the newest accepted item at or before it that is not a
     * schema-0 server-side change ({@link ItemShapes#enteredOf}).
     */
    private static final String HEADS = """
        SELECT %s,
               %s,
               e.version AS source_version, e.command AS source_command, e.payload_schema AS source_schema,
               (e.payload -> 'entered')::text AS source_entered, e.first_accepted AS source_first
        FROM unnest(ARRAY[:ids]::varchar[]) AS named(submission_id)
        JOIN data_submission s ON s.id = named.submission_id
        LEFT JOIN data_template t ON t.uid = s.template_uid
        CROSS JOIN LATERAL (SELECT x.* FROM journal.submission_revision x
                            WHERE x.submission_id = s.id AND x.item_type = 'REVISION'
                            ORDER BY x.version DESC
                            LIMIT 1) i
        LEFT JOIN LATERAL (SELECT y.version, y.command, y.payload_schema, y.payload,
                                  NOT EXISTS (SELECT 1 FROM journal.submission_revision z
                                              WHERE z.submission_id = y.submission_id AND z.item_type = 'REVISION'
                                                AND z.version < y.version) AS first_accepted
                           FROM journal.submission_revision y
                           WHERE y.submission_id = s.id AND y.item_type = 'REVISION' AND y.version <= i.version
                             AND NOT (y.payload_schema = 0 AND y.command IN (%s))
                           ORDER BY y.version DESC
                           LIMIT 1) e ON true""".formatted(IDENTITY, ITEM, serverSideCommands());

    /** A submission's accepted revisions, oldest first, each with its identity record. */
    private static final String STREAM = """
        SELECT %s,
               %s
        FROM data_submission s
        LEFT JOIN data_template t ON t.uid = s.template_uid
        JOIN journal.submission_revision i ON i.submission_id = s.id AND i.item_type = 'REVISION'
        WHERE s.id = :id
        ORDER BY i.version""".formatted(IDENTITY, ITEM);

    /**
     * The versions of the heads of the submissions named, from the primary key alone: one backward probe each.
     * Package-private so that its plan is checked as sent.
     */
    static final String VERSIONS = """
        SELECT r.submission_id, r.version
        FROM unnest(ARRAY[:ids]::varchar[]) AS named(submission_id)
        CROSS JOIN LATERAL (SELECT x.submission_id, x.version
                            FROM journal.submission_revision x
                            WHERE x.submission_id = named.submission_id AND x.item_type = 'REVISION'
                            ORDER BY x.version DESC
                            LIMIT 1) r""";

    /** The id of the submission an installed phone names by this uid. */
    private static final String CLIENT_UID = "SELECT s.id FROM data_submission s WHERE s.uid = :clientUid";

    /**
     * Whether any item names the assignment: a schema-0 item by its uid, which the statement reads from the
     * assignment's id (index {@code idx_submission_revision_assignment_uid}); a schema-1 item by its id (index
     * {@code idx_submission_revision_payload_assignment}). One index entry each, used or not. Any item counts, of any
     * type: an item a later image appends under an assignment is work done under it, so an image that falls back
     * answers on the safe side, and the first entry found ends each probe. Package-private so that its plan is checked
     * as sent.
     */
    static final String ASSIGNMENT_USED = """
        SELECT EXISTS (SELECT 1 FROM journal.submission_revision r
                       WHERE r.metadata ->> 'assignment_uid' = (SELECT a.uid FROM assignment a WHERE a.id = :assignmentId))
            OR EXISTS (SELECT 1 FROM journal.submission_revision r
                       WHERE r.payload ->> 'assignmentId' = :assignmentId)""";

    private final NamedParameterJdbcTemplate jdbc;

    /**
     * An identity record as stored, its form by id.
     *
     * @param rowEnteredStart the creating upload's start of filling the form, or null
     * @param rowEnteredEnd   the creating upload's end of filling the form, or null
     */
    record StoredIdentity(String submissionId, Long serialNumber, String formId, OffsetDateTime created,
                          String creatorId, OffsetDateTime rowEnteredStart, OffsetDateTime rowEnteredEnd) {
    }

    /**
     * An accepted item as stored, with its schema-0 uids turned into ids.
     *
     * @param enteredSource for a head, the item its entered times come from; null for an item of a stream, whose
     *                      source the stream itself holds
     */
    record StoredItem(
        StoredIdentity identity,
        long version,
        String command,
        OffsetDateTime recordedAt,
        String actorUserId,
        String onBehalfOfUserId,
        int payloadSchema,
        String reason,
        String formData,
        String formVersionId,
        String orgUnitId,
        String activityId,
        String assignmentId,
        String progressStatus,
        boolean deleted,
        OffsetDateTime stateReachedAt,
        String payload,
        String payloadDocument,
        String detail,
        EnteredSource enteredSource) {
    }

    /**
     * The item a head's entered times come from.
     *
     * @param entered       its payload's {@code entered}, as text, for schema 1 and later
     * @param firstAccepted whether it is its submission's first accepted revision
     */
    record EnteredSource(long version, String command, int payloadSchema, String entered, boolean firstAccepted) {
    }

    /** The heads of these submissions; one not stored, or without an accepted revision, is left out. */
    List<StoredItem> heads(Collection<String> ids) {
        return jdbc.query(HEADS, new MapSqlParameterSource("ids", ids), (rs, n) -> item(rs, enteredSource(rs)));
    }

    /** A submission's accepted revisions, oldest first; none when it is not stored or has none. */
    List<StoredItem> stream(String id) {
        return jdbc.query(STREAM, new MapSqlParameterSource("id", id), (rs, n) -> item(rs, null));
    }

    /** The versions of these submissions' heads. */
    Map<String, Long> headVersions(Collection<String> ids) {
        Map<String, Long> versions = new HashMap<>();
        jdbc.query(VERSIONS, new MapSqlParameterSource("ids", ids),
            rs -> {
                versions.put(rs.getString("submission_id"), rs.getLong("version"));
            });
        return versions;
    }

    /** Whether any item of the journal names the assignment with this id. */
    boolean assignmentUsed(String assignmentId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(ASSIGNMENT_USED,
            new MapSqlParameterSource("assignmentId", assignmentId), Boolean.class));
    }

    /** The id of the submission an installed phone names by this uid. */
    Optional<String> idOfClientUid(String clientUid) {
        return jdbc.queryForList(CLIENT_UID, new MapSqlParameterSource("clientUid", clientUid), String.class)
            .stream().findFirst();
    }

    private static StoredItem item(ResultSet rs, EnteredSource source) throws SQLException {
        StoredIdentity identity = new StoredIdentity(rs.getString("submission_id"),
            rs.getObject("serial_number", Long.class), rs.getString("form_id"),
            rs.getObject("created", OffsetDateTime.class), rs.getString("created_by_user_id"),
            rs.getObject("row_entered_start", OffsetDateTime.class),
            rs.getObject("row_entered_end", OffsetDateTime.class));
        return new StoredItem(identity, rs.getLong("version"), rs.getString("command"),
            rs.getObject("recorded_at", OffsetDateTime.class), rs.getString("actor_user_id"),
            rs.getString("on_behalf_of_user_id"), rs.getInt("payload_schema"), rs.getString("reason"),
            rs.getString("form_data"), rs.getString("form_version_id"), rs.getString("org_unit_id"),
            rs.getString("activity_id"), rs.getString("assignment_id"), rs.getString("progress_status"),
            rs.getBoolean("deleted"), rs.getObject("state_reached_at", OffsetDateTime.class),
            rs.getString("payload"), rs.getString("payload_document"), rs.getString("detail"), source);
    }

    private static EnteredSource enteredSource(ResultSet rs) throws SQLException {
        Long version = rs.getObject("source_version", Long.class);
        return version == null ? null : new EnteredSource(version, rs.getString("source_command"),
            rs.getInt("source_schema"), rs.getString("source_entered"), rs.getBoolean("source_first"));
    }

    /** The server-side commands, as an SQL list of their names. */
    private static String serverSideCommands() {
        return SubmissionJournal.SERVER_SIDE.stream().map(command -> "'" + command.name() + "'").sorted()
            .collect(Collectors.joining(", "));
    }
}
