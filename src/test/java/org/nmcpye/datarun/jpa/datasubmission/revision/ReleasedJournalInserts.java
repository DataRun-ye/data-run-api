package org.nmcpye.datarun.jpa.datasubmission.revision;

import java.util.List;

/**
 * The journal inserts of the rollback images, copied as released: 6.5.10's (tag {@code v6.5.10}) and 6.5.11's (tag
 * {@code v6.5.11}). The proofs that this release's schema still takes them, and that this release's items equal
 * theirs, run them as they are.
 */
public final class ReleasedJournalInserts {

    private ReleasedJournalInserts() {
    }

    /**
     * 6.5.10's journal insert: {@code SubmissionRevisionWriter.java:25-32}. Its parameters: {@code submissionId},
     * {@code version}, {@code previousVersion}, {@code kind}, {@code command}, {@code actorUserId}, {@code onBehalfOf},
     * {@code reason}.
     */
    public static final String APPEND_SQL = """
        INSERT INTO journal.submission_revision (submission_id, version, previous_version, kind, command, actor_user_id,
                                         on_behalf_of_user_id, reason, form_data, metadata)
        SELECT s.id, s.lock_version, :previousVersion, :kind, :command, :actorUserId, :onBehalfOf, :reason,
               s.form_data, journal.submission_revision_metadata(s)
        FROM data_submission s
        WHERE s.id = :submissionId AND s.lock_version = :version
        """;

    /**
     * 6.5.11's journal insert, release E's: {@code RowChangeRecorder.java:29-45} at {@code v6.5.11}, which names its
     * columns and not the position. Its parameters: {@code submissionId}, {@code version}, {@code previousVersion},
     * {@code command}, {@code actorUserId}, {@code onBehalfOf}, {@code reason}.
     */
    public static final String APPEND_SQL_6_5_11 = """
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

    /**
     * 6.5.10's gap repair: changeset {@code 20261124-c08}, {@code 20261124-submission-revision-gap-repair.xml:48-67},
     * its XML entities unescaped, in the order it runs them in one transaction. A rollback to 6.5.10 runs it at that
     * image's first start.
     */
    public static final List<String> GAP_REPAIR = List.of(
        "SET LOCAL jit = off",
        """
            INSERT INTO journal.submission_revision (submission_id, version, previous_version, kind, command,
                                                     actor_system, form_data, metadata)
            SELECT s.id, s.lock_version,
                   (SELECT max(h.version) FROM journal.submission_revision h WHERE h.submission_id = s.id),
                   'BASELINE', 'GAP_REPAIR', 'MIGRATION', s.form_data, journal.submission_revision_metadata(s)
            FROM data_submission s
            WHERE (coalesce((SELECT max(o.outbox_id) FROM outbox o WHERE o.submission_version IS NULL), 0)
                       > coalesce((SELECT w.outbox_id FROM journal.outbox_watermark w), 0)
                   OR coalesce((SELECT c.id FROM databasechangelog c ORDER BY c.orderexecuted DESC LIMIT 1), '')
                      <> '20261124-c08-submission-revision-gap-repair')
              AND NOT EXISTS (SELECT 1 FROM journal.submission_revision r
                              WHERE r.submission_id = s.id AND r.version >= s.lock_version)
            """,
        """
            INSERT INTO journal.outbox_watermark (outbox_id)
            SELECT coalesce(max(outbox_id), 0) FROM outbox
            ON CONFLICT (singleton) DO UPDATE SET outbox_id = excluded.outbox_id
            """);
}
