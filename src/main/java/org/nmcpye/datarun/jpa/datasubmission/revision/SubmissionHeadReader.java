package org.nmcpye.datarun.jpa.datasubmission.revision;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.nmcpye.datarun.submission.normalized.StoredJson;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads submissions' current state: each one's head, its newest revision in the journal, whose full state is the
 * submission's state now. The one read of heads: every reader of current state reads it here, by submission id or in
 * batches, each through the journal's primary key (submission, version), newest version first, one probe per
 * submission. Read-only; it opens no transaction of its own, so it reads in the caller's.
 *
 * <p>What a revision leaves out (the form, the entry times, the creation time and the creator, which no write changes
 * after creation) is not current state, and is read from the submission's own record by those who need it.</p>
 *
 * <p>It keys by ids only. The rest of the state a head records, its {@code metadata}, names the form version and the
 * placement by the uids phones send, as {@code journal.submission_revision_metadata()} rendered them; this reader hands
 * that on as stored and reads no uid from it.</p>
 */
@Repository
@RequiredArgsConstructor
public class SubmissionHeadReader {

    /** The heads of the submissions named, each the newest revision found through the primary key. */
    private static final String HEADS = """
        SELECT r.submission_id, r.version, r.form_data::text AS document,
               coalesce((r.metadata ->> 'deleted')::boolean, false) AS deleted,
               CASE WHEN r.kind = 'BASELINE'
                    THEN coalesce((r.metadata ->> 'last_modified_date')::timestamptz, r.recorded_at)
                    ELSE r.recorded_at END AS changed_at,
               r.metadata::text AS metadata, r.actor_user_id, r.on_behalf_of_user_id
        FROM unnest(ARRAY[:ids]::varchar[]) AS named(submission_id)
        CROSS JOIN LATERAL (SELECT x.submission_id, x.version, x.kind, x.recorded_at, x.form_data, x.metadata,
                                   x.actor_user_id, x.on_behalf_of_user_id
                            FROM journal.submission_revision x
                            WHERE x.submission_id = named.submission_id
                            ORDER BY x.version DESC
                            LIMIT 1) r""";

    /**
     * The versions of the heads of the submissions named, from the primary key alone: the same lookup as
     * {@code HEADS}, one probe each. Package-private so that its plan is checked as sent.
     */
    static final String VERSIONS = """
        SELECT r.submission_id, r.version
        FROM unnest(ARRAY[:ids]::varchar[]) AS named(submission_id)
        CROSS JOIN LATERAL (SELECT x.submission_id, x.version
                            FROM journal.submission_revision x
                            WHERE x.submission_id = named.submission_id
                            ORDER BY x.version DESC
                            LIMIT 1) r""";

    /**
     * A submission's head: its newest revision, with the state it records, and who made it.
     *
     * @param submissionId     the submission's id ({@code data_submission.id})
     * @param version          the head's version, which is the submission's version
     * @param deleted          whether the submission is deleted at its head
     * @param changedAt        when the head's state was reached: the revision's time, or for a baseline the time the
     *                         state it recorded was reached, as it recorded it ({@code last_modified_date}), else its
     *                         own time
     * @param document         {@code form_data} as the database prints it, so a reader can parse its numbers exactly;
     *                         null when the head holds no document
     * @param metadata         the rest of the state the head records, as stored: the form version, the placement and
     *                         the labels copied from it, status, deleted and times, the form version and placement by
     *                         uid
     * @param actorUserId      the id of the user who made the head's change; null for a baseline, which a system
     *                         command recorded and which names no user
     * @param onBehalfOfUserId the id of the uploader the actor acted for: in a held upload's release, and in a
     *                         conflict's accept (which nothing writes yet); null otherwise
     */
    public record Head(
        String submissionId,
        long version,
        boolean deleted,
        OffsetDateTime changedAt,
        String document,
        JsonNode metadata,
        String actorUserId,
        String onBehalfOfUserId) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    /** The submission's head, or empty when the journal holds no revision of it. */
    public Optional<Head> head(String submissionId) {
        List<Head> heads = heads(Set.of(submissionId));
        return heads.isEmpty() ? Optional.empty() : Optional.of(heads.get(0));
    }

    /**
     * These submissions' heads, one each, in no particular order; a submission the journal holds no revision of is left
     * out.
     */
    public List<Head> heads(Collection<String> submissionIds) {
        if (submissionIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query(HEADS, new MapSqlParameterSource("ids", Set.copyOf(submissionIds)),
            (rs, n) -> new Head(rs.getString("submission_id"), rs.getLong("version"), rs.getBoolean("deleted"),
                rs.getObject("changed_at", OffsetDateTime.class), rs.getString("document"),
                metadata(rs.getString("metadata")), rs.getString("actor_user_id"),
                rs.getString("on_behalf_of_user_id")));
    }

    /**
     * The versions of these submissions' heads; a submission the journal holds no revision of has no entry.
     */
    public Map<String, Long> versions(Collection<String> submissionIds) {
        Map<String, Long> versions = new HashMap<>();
        if (submissionIds.isEmpty()) {
            return versions;
        }
        jdbc.query(VERSIONS, new MapSqlParameterSource("ids", Set.copyOf(submissionIds)),
            rs -> {
                versions.put(rs.getString("submission_id"), rs.getLong("version"));
            });
        return versions;
    }

    private static JsonNode metadata(String text) {
        try {
            return StoredJson.parse(text);
        } catch (JsonProcessingException e) {
            // the column is jsonb, which always prints as JSON; StoredJson's message names only the kind of failure
            throw new IllegalStateException("A revision's metadata is not readable JSON: " + e.getOriginalMessage());
        }
    }
}
