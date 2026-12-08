package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.jpa.datasubmission.revision.ReleasedJournalInserts;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G1;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G3;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.NODES;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.item;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.ordinary;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.uid;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ACTIVITY;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ADMIN;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T1_V1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T5_V1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.DELETER;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FORM_A;
import static org.nmcpye.datarun.characterization.a2.A2Seed.version;

/**
 * This release's journal items equal 6.5.10's for the same upload. Each step runs through the real routes, and this
 * release records the change. A twin submission then takes the same change to its row, and 6.5.10's journal insert, as
 * released ({@link ReleasedJournalInserts#APPEND_SQL}), records it, with the kind 6.5.10's persistence layer computes.
 * The two items agree on every column but the submission they name and the time they were recorded: the twelve 6.5.10
 * wrote, and the item type and payload schema both get from the defaults. A step that writes nothing records nothing
 * on either. Not a golden: the A2 seed and routes, with values invented.
 *
 * <p>One difference is by design, and proved here: where a submission's head and its row disagree on {@code deleted},
 * this release takes the stored kind from the head and 6.5.10 from the row
 * ({@link #whereTheHeadAndTheRowDisagreeOnDeletedTheStoredKindFollowsTheHead}).</p>
 */
class JournalParityIT extends A2GoldenSupport {

    private static final String RELEASE = "/api/v1/admin/heldSubmissions/release";
    private static final String FIELD_1_ID = "a2-user-field1";
    private static final String DELETER_ID = "a2-user-deleter";
    private static final String ADMIN_ID = "1";

    /**
     * Count Z14 of the journal's design note (§7.3), for one submission: its stored kinds that differ from the kind
     * derived from consecutive accepted states, the definition R2 drops the column by.
     */
    private static final String Z14 = """
        WITH k AS (
            SELECT r.kind, r.command,
                   coalesce((r.metadata ->> 'deleted')::boolean, false)              AS deleted,
                   lag(coalesce((r.metadata ->> 'deleted')::boolean, false)) OVER w AS deleted_before,
                   row_number() OVER w                                               AS n
            FROM journal.submission_revision r
            WHERE r.submission_id = :id
            WINDOW w AS (PARTITION BY r.submission_id ORDER BY r.version)
        )
        SELECT count(*) FROM k
        WHERE kind IS DISTINCT FROM CASE
            WHEN command IN ('MIGRATION', 'GAP_REPAIR') THEN 'BASELINE'
            WHEN n = 1                                  THEN 'CREATE'
            WHEN deleted AND NOT deleted_before         THEN 'DELETE'
            WHEN deleted_before AND NOT deleted         THEN 'RESTORE'
            ELSE 'UPDATE' END""";

    /** Every column of an item but the submission it names and when it was recorded. */
    private static final String ITEM = """
        SELECT version, previous_version, kind, command, actor_user_id, actor_system, on_behalf_of_user_id, reason,
               form_data::text AS form_data, metadata::text AS metadata, item_type, payload_schema::int AS payload_schema,
               payload::text AS payload, detail::text AS detail
        FROM journal.submission_revision WHERE submission_id = :id ORDER BY version""";

    /** Each change compared, in order; the class's tests share one instance. */
    private final List<String> compared = new ArrayList<>();

    @BeforeEach
    void forgetTheComparedChanges() {
        compared.clear();
    }

    @Test
    void eachItemEqualsWhatSixFiveTenRecordsForTheSameChange() {
        String uploaded = uid("prtUpld");
        String legacy = uid("prtLegc");
        String deleted = uid("prtDelt");
        String released = uid("prtRels");
        Twin first = new Twin(uploaded);
        Twin second = new Twin(legacy);
        Twin third = new Twin(deleted);
        Twin fourth = new Twin(released);
        ObjectNode release = NODES.objectNode();
        release.set("uids", NODES.arrayNode().add(released));
        release.put("note", "area went live");

        scenario("PARITY", "each change, recorded by this release and by 6.5.10's insert")
            .upload("an upload creates", G3, FIELD_1, formA(G3, uploaded, "first", ASSIGN_T1_V1))
            .action("6.5.10 records it", () -> first.record("UPLOAD", FIELD_1_ID, null, null))
            .upload("a changed re-send", G3, FIELD_1, formA(G3, uploaded, "changed", ASSIGN_T1_V1))
            .action("6.5.10 records it", () -> first.record("UPLOAD", FIELD_1_ID, null, null))
            .upload("the same re-send: nothing", G3, FIELD_1, formA(G3, uploaded, "changed", ASSIGN_T1_V1))
            .action("6.5.10 records nothing", () -> first.record("UPLOAD", FIELD_1_ID, null, null))
            .call("an admin deletes", "DELETE", "/api/v1/dataSubmission/" + uploaded, ADMIN, null)
            .action("6.5.10 records it", () -> first.record("ADMIN_DELETE", ADMIN_ID, null, null))
            .upload("a changed re-send onto the deleted submission", G3, FIELD_1,
                formA(G3, uploaded, "again", ASSIGN_T1_V1))
            .action("6.5.10 records it", () -> first.record("UPLOAD", FIELD_1_ID, null, null))
            .upload("a legacy upload creates", G1, FIELD_1, formA(G1, legacy, "legacy", ASSIGN_T1_V1))
            .action("6.5.10 records it", () -> second.record("LEGACY_UPLOAD", FIELD_1_ID, null, null))
            .upload("a deleter creates", G3, DELETER, formA(G3, deleted, "first", ASSIGN_T5_V1))
            .action("6.5.10 records it", () -> third.record("UPLOAD", DELETER_ID, null, null))
            .upload("and sends deleted=true", G3, DELETER,
                formA(G3, deleted, "first", ASSIGN_T5_V1).set("deleted", true))
            .action("6.5.10 records it", () -> third.record("UPLOAD", DELETER_ID, null, null))
            .goLive("campaign", null, null, "2099-01-01T00:00:00Z")
            .upload("held before the go-live", G3, FIELD_1, formA(G3, released, "held", ASSIGN_T1_V1))
            .call("the admin releases it with a note", "POST", RELEASE, ADMIN, release)
            .action("6.5.10 records it", () -> fourth.record("HELD_RELEASE", ADMIN_ID, FIELD_1_ID, "area went live"));

        assertThat(compared).as("each change compared once, on both").containsExactly(
            "prtUpld:0 CREATE UPLOAD", "prtUpld:1 UPDATE UPLOAD", "prtUpld:2 DELETE ADMIN_DELETE",
            "prtUpld:3 UPDATE UPLOAD", "prtLegc:0 CREATE LEGACY_UPLOAD", "prtDelt:0 CREATE UPLOAD",
            "prtDelt:1 DELETE UPLOAD", "prtRels:0 CREATE HELD_RELEASE");
    }

    /** A submission sent already deleted is created deleted, by both. */
    @Test
    void aFirstUploadAlreadyDeletedIsCreatedDeletedByBoth() {
        String uid = uid("prtFdel");
        Twin twin = new Twin(uid);

        scenario("PARITY", "a first upload sent already deleted")
            .upload("a deleter creates it deleted", G3, DELETER,
                formA(G3, uid, "first", ASSIGN_T5_V1).set("deleted", true))
            .action("6.5.10 records it", () -> twin.record("UPLOAD", DELETER_ID, null, null));

        assertThat(compared).containsExactly("prtFdel:0 CREATE UPLOAD");
        assertThat(jdbc.queryForObject("""
                SELECT metadata ->> 'deleted' FROM journal.submission_revision r JOIN data_submission s
                ON s.id = r.submission_id WHERE s.uid = :uid""", Map.of("uid", uid), String.class))
            .isEqualTo("true");
    }

    /**
     * A release by filter takes every upload held before the go-live in one call; each becomes its own submission,
     * credited to its own uploader, with the admin's note, as 6.5.10 records it.
     */
    @Test
    void aBatchReleaseRecordsEachUploadAsSixFiveTenDoes() {
        String first = uid("prtBat1");
        String second = uid("prtBat2");
        Twin one = new Twin(first);
        Twin two = new Twin(second);
        ObjectNode release = NODES.objectNode();
        release.set("filter", NODES.objectNode().put("activity", ACTIVITY));
        release.put("note", "the campaign went live");

        scenario("PARITY", "a release by filter")
            .goLive("campaign", null, null, "2099-01-01T00:00:00Z")
            .upload("held before the go-live", G3, FIELD_1, formA(G3, first, "one", ASSIGN_T1_V1))
            .upload("another uploader's, held too", G3, DELETER, formA(G3, second, "two", ASSIGN_T5_V1))
            .call("the admin releases the campaign", "POST", RELEASE, ADMIN, release)
            .action("6.5.10 records the first", () -> one.record("HELD_RELEASE", ADMIN_ID, FIELD_1_ID,
                "the campaign went live"))
            .action("6.5.10 records the second", () -> two.record("HELD_RELEASE", ADMIN_ID, DELETER_ID,
                "the campaign went live"));

        assertThat(compared).containsExactly("prtBat1:0 CREATE HELD_RELEASE", "prtBat2:0 CREATE HELD_RELEASE");
    }

    /**
     * Where a submission's head and its row disagree on {@code deleted}, this release takes the stored kind from the
     * head and 6.5.10 from the row. The head is right for the stored kind:
     * <ul>
     *   <li>the kind is what a revision did, an effect derived from consecutive accepted states (README, the journal's
     *       shape); count Z14 compares every stored kind with that derivation, and R2 drops the column only when it
     *       counts none. The head's kind keeps Z14 at 0; the row's adds one;</li>
     *   <li>an item names its predecessor, the head ({@code previous_version}, which the no-gap trigger requires), so
     *       its kind describes the change from that recorded state, not from a row state no item records;</li>
     *   <li>the two disagree only after the row's state was changed outside a revision, without raising its version
     *       (a raised version fails the no-gap trigger on both): what operations SQL must never do, and what integrity
     *       check 11d counts. 6.5.10 reads no kind but {@code BASELINE}, and the outbox event follows the state after
     *       the change, so neither a rollback nor the old analytics see a difference.</li>
     * </ul>
     * The other way round, a deleted head and a live row, both store {@code UPDATE}: the row is live, and a stored
     * kind cannot say {@code RESTORE} ({@code ck_submission_revision_kind}), so the two agree, and Z14 counts both.
     */
    @Test
    void whereTheHeadAndTheRowDisagreeOnDeletedTheStoredKindFollowsTheHead() {
        String deletedOutside = uid("prtHdel");
        String restoredOutside = uid("prtHres");
        Twin deleting = new Twin(deletedOutside);
        Twin restoring = new Twin(restoredOutside);
        List<Map<String, Object>> differing = new ArrayList<>();
        String outside = """
            UPDATE data_submission
            SET deleted = :deleted, deleted_at = CASE WHEN CAST(:deleted AS boolean) THEN timezone('UTC', now()) END
            WHERE uid IN (:uid, :twin)""";

        scenario("PARITY", "the head and the row disagreeing on deleted")
            .upload("an upload creates", G3, FIELD_1, formA(G3, deletedOutside, "first", ASSIGN_T1_V1))
            .action("6.5.10 records it", () -> deleting.record("UPLOAD", FIELD_1_ID, null, null))
            .sql("the rows deleted outside a revision, their versions kept", outside,
                outsideChange(deletedOutside, deleting, true))
            .action("the head is live, the row deleted (check 11d)", () -> {
                assertThat(headAndRowDeleted(deletedOutside)).containsExactly(false, true);
                return null;
            })
            .upload("a changed re-send", G3, FIELD_1, formA(G3, deletedOutside, "changed", ASSIGN_T1_V1))
            .action("6.5.10 records it from the row", () -> differing.addAll(
                deleting.recordBoth("UPLOAD", FIELD_1_ID, null, null)))
            .upload("another upload creates", G3, FIELD_1, formA(G3, restoredOutside, "first", ASSIGN_T1_V1))
            .action("6.5.10 records it", () -> restoring.record("UPLOAD", FIELD_1_ID, null, null))
            .call("an admin deletes it", "DELETE", "/api/v1/dataSubmission/" + restoredOutside, ADMIN, null)
            .action("6.5.10 records it", () -> restoring.record("ADMIN_DELETE", ADMIN_ID, null, null))
            .sql("the rows made live outside a revision, their versions kept", outside,
                outsideChange(restoredOutside, restoring, false))
            .upload("a changed re-send", G3, FIELD_1, formA(G3, restoredOutside, "changed", ASSIGN_T1_V1))
            .action("6.5.10 records it", () -> restoring.record("UPLOAD", FIELD_1_ID, null, null));

        Map<String, Object> ours = new HashMap<>(differing.get(0));
        Map<String, Object> sixFiveTens = new HashMap<>(differing.get(1));
        assertThat(ours).containsEntry("version", 1L).containsEntry("kind", "DELETE");
        assertThat(sixFiveTens).containsEntry("version", 1L).containsEntry("kind", "UPDATE");
        ours.remove("kind");
        sixFiveTens.remove("kind");
        assertThat(ours).as("every other column equal").isEqualTo(sixFiveTens);
        assertThat(headAndRowDeleted(deletedOutside)).as("the head and the row agree again").containsExactly(true, true);
        assertThat(z14(deleting.id)).as("Z14 on this release's stream: the stored kind is the derived one").isZero();
        assertThat(z14(deleting.twinId)).as("Z14 on 6.5.10's stream").isEqualTo(1L);

        assertThat(compared).containsExactly("prtHdel:0 CREATE UPLOAD", "prtHres:0 CREATE UPLOAD",
            "prtHres:1 DELETE ADMIN_DELETE", "prtHres:2 UPDATE UPLOAD");
        assertThat(z14(restoring.id)).as("a restore outside a revision, on this release's stream").isEqualTo(1L);
        assertThat(z14(restoring.twinId)).as("and on 6.5.10's").isEqualTo(1L);
    }

    private static Map<String, Object> outsideChange(String uid, Twin twin, boolean deleted) {
        Map<String, Object> params = new HashMap<>();
        params.put("uid", uid);
        params.put("twin", twin.twinUid);
        params.put("deleted", deleted);
        return params;
    }

    /** Whether the submission's head records it deleted, and whether its row is. */
    private List<Boolean> headAndRowDeleted(String uid) {
        return jdbc.queryForObject("""
                SELECT coalesce((r.metadata ->> 'deleted')::boolean, false) AS head, coalesce(s.deleted, false) AS row
                FROM data_submission s
                JOIN journal.submission_revision r ON r.submission_id = s.id
                 AND r.version = (SELECT max(x.version) FROM journal.submission_revision x
                                  WHERE x.submission_id = s.id)
                WHERE s.uid = :uid""", Map.of("uid", uid),
            (rs, n) -> List.of(rs.getBoolean("head"), rs.getBoolean("row")));
    }

    private long z14(String submissionId) {
        return jdbc.queryForObject(Z14, Map.of("id", submissionId), Long.class);
    }

    private static A2Payloads.Item formA(A2Payloads.Group group, String uid, String name, String assignment) {
        return item(group, uid, FORM_A, version("FORM_A.v1"), assignment, ordinary(group, uid, name, "r1", "s1", 1));
    }

    /**
     * A submission written through the routes, and its twin, which 6.5.10's insert records: after each step the twin's
     * row takes the submission's state, and the insert records the change.
     */
    private final class Twin {
        private final String uid;
        private final String twinUid;
        private String id;
        private String twinId;

        Twin(String uid) {
            this.uid = uid;
            this.twinUid = ("a2tw" + uid.substring(4)).substring(0, 11);
        }

        /** Records the step's change on the twin, as 6.5.10 records it, and compares the two items. */
        Object record(String command, String actor, String onBehalfOf, String reason) {
            List<Map<String, Object>> both = recordBoth(command, actor, onBehalfOf, reason);
            if (!both.isEmpty()) {
                Map<String, Object> ours = both.get(0);
                assertThat(ours).as(uid + " at version " + ours.get("version")).isEqualTo(both.get(1));
                compared.add(uid.substring(2, 9) + ":" + ours.get("version") + " " + ours.get("kind") + " "
                    + ours.get("command"));
            }
            return null;
        }

        /**
         * Records the step's change on the twin, as 6.5.10 records it, and returns this release's item and 6.5.10's,
         * in that order; none when the step changed nothing.
         */
        List<Map<String, Object>> recordBoth(String command, String actor, String onBehalfOf, String reason) {
            List<Map<String, Object>> both = new ArrayList<>();
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                id = id != null ? id : jdbc.queryForObject("SELECT id FROM data_submission WHERE uid = :uid",
                    Map.of("uid", uid), String.class);
                List<Map<String, Object>> items = jdbc.queryForList(ITEM, Map.of("id", id));
                Long before = twinId == null ? null : twinVersion();
                long after = (Long) items.get(items.size() - 1).get("version");
                if (before != null && before == after) {
                    return;
                }
                boolean deletedBefore = twinId != null && Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT deleted FROM data_submission WHERE id = :id", Map.of("id", twinId), Boolean.class));
                copyTheRow();
                boolean deletedAfter = Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT deleted FROM data_submission WHERE id = :id", Map.of("id", twinId), Boolean.class));
                // 6.5.10's DefaultDataSubmissionService.record: the kind from the row as loaded and as flushed
                String kind = before == null ? "CREATE" : !deletedBefore && deletedAfter ? "DELETE" : "UPDATE";
                int recorded = jdbc.update(ReleasedJournalInserts.APPEND_SQL, new MapSqlParameterSource()
                    .addValue("submissionId", twinId)
                    .addValue("version", after)
                    .addValue("previousVersion", before, Types.BIGINT)
                    .addValue("kind", kind)
                    .addValue("command", command)
                    .addValue("actorUserId", actor)
                    .addValue("onBehalfOf", onBehalfOf, Types.VARCHAR)
                    .addValue("reason", reason, Types.VARCHAR));
                assertThat(recorded).isEqualTo(1);

                Map<String, Object> ours = items.get(items.size() - 1);
                List<Map<String, Object>> twins = jdbc.queryForList(ITEM, Map.of("id", twinId));
                assertThat(twins).as("one item per change on the twin too").hasSize(items.size());
                assertThat(ours).containsEntry("item_type", "REVISION").containsEntry("payload_schema", 0)
                    .containsEntry("payload", null).containsEntry("detail", null);
                both.add(ours);
                both.add(twins.get(twins.size() - 1));
            });
            return both;
        }

        private long twinVersion() {
            return jdbc.queryForObject("SELECT lock_version FROM data_submission WHERE id = :id",
                Map.of("id", twinId), Long.class);
        }

        /** The twin's row takes the submission's every column but its keys: as the same upload would leave it. */
        private void copyTheRow() {
            if (twinId == null) {
                twinId = ("TW" + id.substring(2)).substring(0, id.length());
                jdbc.update("""
                    INSERT INTO data_submission (id, uid, template_uid, template_version_uid, template_version_no,
                                                 assignment_uid, activity_uid, team_uid, team_code, org_unit_uid,
                                                 org_unit_code, org_unit_name, status, start_entry_time,
                                                 finished_entry_time, form_data, lock_version, created_by,
                                                 created_by_user_id, created_date, last_modified_by,
                                                 last_modified_date, deleted, deleted_at)
                    SELECT :twinId, :twinUid, template_uid, template_version_uid, template_version_no,
                           assignment_uid, activity_uid, team_uid, team_code, org_unit_uid, org_unit_code,
                           org_unit_name, status, start_entry_time, finished_entry_time, form_data, lock_version,
                           created_by, created_by_user_id, created_date, last_modified_by, last_modified_date,
                           deleted, deleted_at
                    FROM data_submission WHERE id = :id""",
                    Map.of("twinId", twinId, "twinUid", twinUid, "id", id));
                return;
            }
            jdbc.update("""
                UPDATE data_submission t
                SET (template_version_uid, template_version_no, assignment_uid, activity_uid, team_uid, team_code,
                     org_unit_uid, org_unit_code, org_unit_name, status, start_entry_time, finished_entry_time,
                     form_data, lock_version, last_modified_by, last_modified_date, deleted, deleted_at)
                  = (SELECT template_version_uid, template_version_no, assignment_uid, activity_uid, team_uid,
                            team_code, org_unit_uid, org_unit_code, org_unit_name, status, start_entry_time,
                            finished_entry_time, form_data, lock_version, last_modified_by, last_modified_date,
                            deleted, deleted_at
                     FROM data_submission s WHERE s.id = :id)
                WHERE t.id = :twinId""", Map.of("twinId", twinId, "id", id));
        }
    }
}
