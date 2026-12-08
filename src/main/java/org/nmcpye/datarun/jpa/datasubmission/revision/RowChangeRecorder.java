package org.nmcpye.datarun.jpa.datasubmission.revision;

import lombok.RequiredArgsConstructor;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Attribution;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Command;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.sql.Types;

/**
 * Records a change of the old row ({@code data_submission}) as a schema-0 item, by copying the row into the journal:
 * today's shape, which this release still writes (readers before writers). It writes the columns 6.5.10's writer
 * names and no other, so the defaults mark the item an accepted revision of payload schema 0, and its rows equal
 * 6.5.10's for the same change. R1 replaces it with an append of schema-1 items.
 *
 * <p>The state is copied by the database: {@code form_data} as it is, and the other columns through
 * {@code journal.submission_revision_metadata()}, the definition the baseline and the reconciliation check use too.
 * The kind it still stores is derived from consecutive accepted states, as the journal's shape defines it (README):
 * {@code CREATE} without a previous version, {@code DELETE} when the row is deleted and the accepted state before it
 * was not, {@code UPDATE} otherwise. The accepted state before it is the head, which the item names as its previous
 * version, not the row as loaded, which 6.5.10 reads: the two differ only after the row's state was changed outside a
 * revision (integrity check 11d), and then the head's kind is the one count Z14 derives, which R2 needs at zero
 * ({@code JournalParityIT}).</p>
 */
@RequiredArgsConstructor
class RowChangeRecorder {

    private static final String COPY_THE_ROW = """
        INSERT INTO journal.submission_revision (submission_id, version, previous_version, kind, command, actor_user_id,
                                                 on_behalf_of_user_id, reason, form_data, metadata)
        SELECT s.id, s.lock_version, :previousVersion,
               CASE WHEN CAST(:previousVersion AS bigint) IS NULL THEN 'CREATE'
                    WHEN coalesce(s.deleted, false) AND NOT coalesce(before.deleted, false) THEN 'DELETE'
                    ELSE 'UPDATE' END,
               :command, :actorUserId, :onBehalfOf, :reason, s.form_data, journal.submission_revision_metadata(s)
        FROM data_submission s
        LEFT JOIN LATERAL (SELECT coalesce((x.metadata ->> 'deleted')::boolean,
                                           (x.payload ->> 'deleted')::boolean) AS deleted
                           FROM journal.submission_revision x
                           WHERE x.submission_id = s.id AND x.item_type = 'REVISION'
                           ORDER BY x.version DESC
                           LIMIT 1) before ON true
        WHERE s.id = :submissionId AND s.lock_version = :version
        """;

    private final NamedParameterJdbcTemplate jdbc;

    /** See {@link SubmissionJournal#recordRowChange}. */
    void record(String submissionId, long version, Long previousVersion, Command command, Attribution attribution) {
        int recorded = jdbc.update(COPY_THE_ROW, new MapSqlParameterSource()
            .addValue("submissionId", submissionId)
            .addValue("version", version)
            .addValue("previousVersion", previousVersion, Types.BIGINT)
            .addValue("command", command.name())
            .addValue("actorUserId", attribution.actorUserId())
            .addValue("onBehalfOf", attribution.onBehalfOfUserId(), Types.VARCHAR)
            .addValue("reason", attribution.reason(), Types.VARCHAR));
        if (recorded != 1) {
            throw new IllegalStateException(
                "Submission " + submissionId + " is not stored at version " + version + " after its change");
        }
    }
}
