package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.jpa.datasubmission.revision.ReleasedJournalInserts;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G1;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G3;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.NODES;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.item;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.ordinary;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.uid;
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
 */
class JournalParityIT extends A2GoldenSupport {

    private static final String RELEASE = "/api/v1/admin/heldSubmissions/release";
    private static final String FIELD_1_ID = "a2-user-field1";
    private static final String DELETER_ID = "a2-user-deleter";
    private static final String ADMIN_ID = "1";

    /** Every column of an item but the submission it names and when it was recorded. */
    private static final String ITEM = """
        SELECT version, previous_version, kind, command, actor_user_id, actor_system, on_behalf_of_user_id, reason,
               form_data::text AS form_data, metadata::text AS metadata, item_type, payload_schema::int AS payload_schema,
               payload::text AS payload, detail::text AS detail
        FROM journal.submission_revision WHERE submission_id = :id ORDER BY version""";

    private final List<String> compared = new ArrayList<>();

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
                assertThat(ours).as(uid + " at version " + after).isEqualTo(twins.get(twins.size() - 1));
                assertThat(ours).containsEntry("item_type", "REVISION").containsEntry("payload_schema", 0)
                    .containsEntry("payload", null).containsEntry("detail", null);
                compared.add(uid.substring(2, 9) + ":" + after + " " + ours.get("kind") + " " + ours.get("command"));
            });
            return null;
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
