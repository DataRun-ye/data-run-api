package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.nmcpye.datarun.characterization.a2.A2Payloads.Group;
import org.nmcpye.datarun.characterization.a2.A2Payloads.Item;
import org.nmcpye.datarun.jpa.datasubmission.conflict.ConflictRehearsal;
import org.nmcpye.datarun.jpa.datasubmission.revision.JournalReconciliation;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G0;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G1;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G3;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.households;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.item;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.ordinary;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.uid;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ADMIN;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T1_V1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T1_V2;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T3_V3;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T1_V5;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T5_V1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.DELETER;
import static org.nmcpye.datarun.characterization.a2.A2Seed.EDITOR;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_2;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FORM_A;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FORM_R;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_ONE;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_ONE_GRANTS;
import static org.nmcpye.datarun.characterization.a2.A2Seed.HOUSE_V1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.HOUSE_V2;
import static org.nmcpye.datarun.characterization.a2.A2Seed.VILLAGE_5;
import static org.nmcpye.datarun.characterization.a2.A2Seed.VILLAGE_5_NAME;
import static org.nmcpye.datarun.characterization.a2.A2Seed.version;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Conflict detection switched on, through the production filter chain, on the A2 seed (spec, Conflicts): server-side
 * changes are seeded as their methods will write them ({@link ReviewSeed}). Every upload item is answered
 * {@code updated} or refused exactly as today; what changes is what the server keeps.
 * <ul>
 *   <li>An unchanged re-send, and a copy equal to the current state, write nothing, with or without row ids.</li>
 *   <li>A changed copy after a server-side change is kept aside, with its base version, its route's shape and whether
 *       its rows lack ids; re-sent while open, it counts or replaces the copy.</li>
 *   <li>A kept conflict stays kept under unchanged re-sends; a plain accept is the uploader's next base.</li>
 *   <li>After a move, unchanged re-sends write nothing and are no longer refused, and a changed copy the upload checks
 *       refuse for access is kept aside; any other refusal, and an access refusal without a move, stands.</li>
 *   <li>Another user's copy is checked first and refused as today, never queued; an authorized one takes the first
 *       revision as its base.</li>
 *   <li>A detection error keeps the copy aside and never fails the item; practice uploads are not detected.</li>
 * </ul>
 * Not a golden: it reads the database directly.
 */
@TestPropertySource(properties = "datarun.activation.conflict-detection=true")
class ConflictDetectionIT extends A2GoldenSupport {

    @MockitoSpyBean
    private SubmissionJournal journalReader;

    @Autowired
    private DataSource dataSource;

    private ReviewSeed seed;

    @BeforeEach
    void seedServerSideChanges() {
        seed = new ReviewSeed(jdbc, transactionManager);
    }

    // ---------------------------------------------------------------- changes nothing

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Group.class, names = {"G3", "G0"})
    void anUnchangedReSendAfterAServerSideEditChangesNothing(Group group) throws Exception {
        String uid = uid("cdSame" + group.name());
        assertThat(answer(upload(group, FIELD_1, formA(group, uid, "first")))).isEqualTo(created(uid));
        seed.edit(uid, ADMIN, "edited on the server");

        for (int i = 0; i < 3; i++) {
            assertThat(answer(upload(group, FIELD_1, formA(group, uid, "first")))).isEqualTo(updated(uid));
        }

        assertThat(revisions(uid)).containsExactly("0 CREATE " + command(group), "1 UPDATE EDIT");
        assertThat(conflicts(uid)).isEmpty();
        assertThat(reconciliation(uid)).isEmpty();
    }

    /** Apps 5.2 and 5.3 send rows without ids; the legacy route used to mint new ones, and write, at every re-send. */
    @Test
    void aCopyWithoutRowIdsReSentUnchangedWritesNothing() throws Exception {
        String uid = uid("cdG0Same");
        assertThat(answer(upload(G0, FIELD_1, formA(G0, uid, "first")))).isEqualTo(created(uid));

        for (int i = 0; i < 3; i++) {
            assertThat(answer(upload(G0, FIELD_1, formA(G0, uid, "first")))).isEqualTo(updated(uid));
        }

        assertThat(revisions(uid)).containsExactly("0 CREATE LEGACY_UPLOAD");
        assertThat(conflicts(uid)).isEmpty();
    }

    @Test
    void aCopyEqualToTheCurrentStateChangesNothing() throws Exception {
        String uid = uid("cdCurrent");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        seed.edit(uid, ADMIN, "edited on the server");

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "edited on the server")))).isEqualTo(updated(uid));

        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE EDIT");
        assertThat(conflicts(uid)).isEmpty();
    }

    /**
     * Phones never send a status, but API callers can, and an upload writes it: a copy that changes only the status is
     * a changed copy, saved as today, or kept aside after a server-side change; re-sent unchanged, it writes nothing.
     */
    @Test
    void aCopyThatChangesOnlyTheStatusIsAChangedCopy() throws Exception {
        String uid = uid("cdStatus");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        Item done = formA(G3, uid, "first");
        done.node.put("status", "DONE");

        assertThat(answer(upload(G3, FIELD_1, done))).isEqualTo(updated(uid));
        assertThat(revisions(uid)).as("saved as today").containsExactly("0 CREATE UPLOAD", "1 UPDATE UPLOAD");
        assertThat(jdbc.queryForObject("SELECT status FROM data_submission WHERE uid = :uid", Map.of("uid", uid),
            String.class)).isEqualTo("DONE");

        seed.edit(uid, ADMIN, "edited on the server");
        Item cancelled = formA(G3, uid, "first");
        cancelled.node.put("status", "CANCELLED");
        assertThat(answer(upload(G3, FIELD_1, done))).as("unchanged").isEqualTo(updated(uid));
        assertThat(answer(upload(G3, FIELD_1, cancelled))).as("changed").isEqualTo(updated(uid));

        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE UPLOAD", "2 UPDATE EDIT");
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("cause", "SERVER_SIDE_CHANGE").containsEntry("base_version", 1L));
    }

    /**
     * An update never writes the form version (golden W1-07), so a copy that names another version of the form, with
     * identical data, changes nothing, even after a server-side change.
     */
    @Test
    void aCopyThatDiffersOnlyInItsFormVersionChangesNothing() throws Exception {
        String uid = uid("cdVersion");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        seed.edit(uid, ADMIN, "edited on the server");

        assertThat(answer(upload(G3, FIELD_1, item(G3, uid, FORM_A, version("FORM_A.v2"), ASSIGN_T1_V1,
            ordinary(G3, uid, "first", "r1", "s1", 1))))).isEqualTo(updated(uid));

        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE EDIT");
        assertThat(conflicts(uid)).isEmpty();
    }

    /**
     * The stored state is compared exactly, as the database prints it: a decimal of 20 significant digits, and a copy
     * whose value differs from it only past a binary double's precision, is a changed copy, not one equal to the current
     * state, so after a server-side change it is kept aside.
     */
    @Test
    void theStoredStateIsComparedExactlyPastADoublesPrecision() throws Exception {
        String uid = uid("cdExact");
        ObjectNode stored = ordinary(G3, uid, "first", "r1", "s1", 1);
        ((ObjectNode) stored.get("main")).put("a2_amount", new java.math.BigDecimal("1.2345678901234567891"));
        seed.storedBeforeTheJournal(uid, FIELD_1, ASSIGN_T1_V1, version("FORM_A.v1"), stored.toString());
        seed.edit(uid, ADMIN, "edited on the server");
        Item copy = formA(G3, uid, "edited on the server");
        ((ObjectNode) copy.node.get("formData").get("main"))
            .put("a2_amount", new java.math.BigDecimal("1.2345678901234567892"));

        assertThat(answer(upload(G3, FIELD_1, copy))).isEqualTo(updated(uid));

        assertThat(revisions(uid)).containsExactly("3 BASELINE MIGRATION", "4 UPDATE EDIT");
        assertThat(conflicts(uid)).as("not equal to the current state").singleElement()
            .satisfies(conflict -> assertThat(conflict).containsEntry("cause", "SERVER_SIDE_CHANGE")
                .containsEntry("base_version", 3L));
    }

    @Test
    void withoutAServerSideChangeAChangedCopyIsSavedAsToday() throws Exception {
        String uid = uid("cdApply");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed on the phone")))).isEqualTo(updated(uid));

        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE UPLOAD");
        assertThat(conflicts(uid)).isEmpty();
    }

    // ---------------------------------------------------------------- kept aside

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Group.class, names = {"G3", "G0"})
    void aChangedCopyAfterAServerSideEditIsKeptAside(Group group) throws Exception {
        String uid = uid("cdKept" + group.name());
        assertThat(answer(upload(group, FIELD_1, formA(group, uid, "first")))).isEqualTo(created(uid));
        seed.edit(uid, ADMIN, "edited on the server");
        Item changed = formA(group, uid, "changed on the phone");

        assertThat(answer(upload(group, FIELD_1, changed))).isEqualTo(updated(uid));

        assertThat(revisions(uid)).as("the submission is unchanged")
            .containsExactly("0 CREATE " + command(group), "1 UPDATE EDIT");
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> {
            assertThat(conflict).containsEntry("state", "OPEN").containsEntry("cause", "SERVER_SIDE_CHANGE")
                .containsEntry("base_version", 0L).containsEntry("uploader_user_id", seed.userId(FIELD_1))
                .containsEntry("rows_lack_ids", group == G0)
                .containsEntry("upload_route", group.versioned() ? "VERSIONED" : "LEGACY")
                .containsEntry("resend_count", 0).containsEntry("version", 0L);
            JsonNode copy = json.readTree(conflict.get("phone_copy").toString());
            assertThat(copy.get("formData")).as("the document as received, rows without ids left so")
                .isEqualTo(changed.node.get("formData"));
            assertThat(copy.get("uid").asText()).isEqualTo(uid);
        });
    }

    @Test
    void aReSendWhileOpenCountsTheSameCopyOrReplacesItWithADifferentOne() throws Exception {
        String uid = uid("cdResend");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        seed.edit(uid, ADMIN, "edited on the server");
        upload(G3, FIELD_1, formA(G3, uid, "changed on the phone"));
        Map<String, Object> opened = conflicts(uid).get(0);

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed on the phone")))).isEqualTo(updated(uid));
        Map<String, Object> again = conflicts(uid).get(0);
        assertThat(again).containsEntry("resend_count", 1).containsEntry("version", 0L)
            .containsEntry("first_received_at", opened.get("first_received_at"));
        assertThat((java.sql.Timestamp) again.get("last_received_at"))
            .isAfter((java.sql.Timestamp) opened.get("last_received_at"));

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed again")))).isEqualTo(updated(uid));
        assertThat(conflicts(uid)).singleElement().satisfies(replaced -> {
            assertThat(replaced).containsEntry("state", "OPEN").containsEntry("resend_count", 2)
                .containsEntry("version", 1L).containsEntry("first_received_at", opened.get("first_received_at"));
            assertThat(json.readTree(replaced.get("phone_copy").toString()).at("/formData/main/a2_name").asText())
                .isEqualTo("changed again");
        });
        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE EDIT");
    }

    /**
     * An open conflict always holds the uploader's newest copy: while it is open, a copy equal to the base, or to the
     * current state, replaces the kept copy instead of changing nothing, and the same copy again only counts. Nothing
     * is written to the submission, so an accept can never apply a copy the phone abandoned.
     */
    @Test
    void anOpenConflictAlwaysHoldsTheUploadersNewestCopy() throws Exception {
        String uid = uid("cdNewest");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        seed.edit(uid, ADMIN, "edited on the server");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed on the phone")))).isEqualTo(updated(uid));

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).as("equal to the base")
            .isEqualTo(updated(uid));
        assertThat(keptName(uid)).isEqualTo("first");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "edited on the server")))).as("equal to the current state")
            .isEqualTo(updated(uid));
        assertThat(keptName(uid)).isEqualTo("edited on the server");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "edited on the server")))).as("the same again")
            .isEqualTo(updated(uid));

        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("state", "OPEN").containsEntry("version", 2L).containsEntry("resend_count", 3));
        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE EDIT");
    }

    /**
     * A conflict kept aside for a detection error is open too: with no server-side change, the uploader's next copy,
     * which would otherwise be saved, replaces the kept one, and its cause stays.
     */
    @Test
    void anUploaderWithAnOpenConflictNeverWritesTheSubmission() throws Exception {
        String uid = uid("cdOpenOnly");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        doAnswer(invocation -> jdbc.getJdbcTemplate().queryForObject("SELECT 1 / 0", Integer.class))
            .doCallRealMethod()
            .when(journalReader).revisions(anyString());
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed on the phone")))).isEqualTo(updated(uid));

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed again")))).isEqualTo(updated(uid));

        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD");
        assertThat(keptName(uid)).isEqualTo("changed again");
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("cause", "DETECTION_ERROR").containsEntry("version", 1L)
            .containsEntry("base_version", 0L));
    }

    @Test
    void aKeptConflictStaysKeptUnderUnchangedReSends() throws Exception {
        String uid = uid("cdKeep");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        seed.edit(uid, ADMIN, "edited on the server");
        upload(G3, FIELD_1, formA(G3, uid, "changed on the phone"));
        seed.keep(conflictId(uid), ADMIN);

        for (int i = 0; i < 3; i++) {
            assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed on the phone")))).isEqualTo(updated(uid));
        }

        assertThat(conflicts(uid)).singleElement().satisfies(kept -> assertThat(kept).containsEntry("state", "KEPT"));
        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE EDIT");
    }

    /** A plain accept leaves the state equal to the uploader's copy: it is their base for what comes next. */
    @Test
    void aPlainAcceptIsTheUploadersNextBaseAndAnAcceptThatReappliedEditsIsNot() throws Exception {
        String plain = uid("cdAccept");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, plain, "first")))).isEqualTo(created(plain));
        seed.edit(plain, ADMIN, "edited on the server");
        upload(G3, FIELD_1, formA(G3, plain, "changed on the phone"));
        seed.accept(conflictId(plain), ADMIN, false, null);

        assertThat(answer(upload(G3, FIELD_1, formA(G3, plain, "changed on the phone")))).isEqualTo(updated(plain));
        assertThat(answer(upload(G3, FIELD_1, formA(G3, plain, "changed after the accept"))))
            .isEqualTo(updated(plain));
        assertThat(revisions(plain)).as("saved: no server-side change since the accept")
            .containsExactly("0 CREATE UPLOAD", "1 UPDATE EDIT", "2 UPDATE CONFLICT_ACCEPT", "3 UPDATE UPLOAD");

        String reapplied = uid("cdReapply");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, reapplied, "first")))).isEqualTo(created(reapplied));
        seed.edit(reapplied, ADMIN, "edited on the server");
        upload(G3, FIELD_1, formA(G3, reapplied, "changed on the phone"));
        seed.accept(conflictId(reapplied), ADMIN, true, "edited on the server");

        assertThat(answer(upload(G3, FIELD_1, formA(G3, reapplied, "changed after the accept"))))
            .isEqualTo(updated(reapplied));
        assertThat(revisions(reapplied)).as("kept aside: the edit since the base still stands")
            .containsExactly("0 CREATE UPLOAD", "1 UPDATE EDIT", "2 UPDATE CONFLICT_ACCEPT");
        assertThat(conflicts(reapplied)).extracting(conflict -> conflict.get("state"))
            .containsExactlyInAnyOrder("ACCEPTED", "OPEN");
    }

    /** After field1's own accepted copy (their base, revision 2), the only change is the editor's accepted copy. */
    @Test
    void anotherUploadersAcceptIsAServerSideChange() throws Exception {
        String uid = uid("cdOtherAcc");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        seed.edit(uid, ADMIN, "edited on the server");
        upload(G3, FIELD_1, formA(G3, uid, "field1's copy"));
        seed.accept(conflictId(uid), ADMIN, false, null);
        upload(G3, EDITOR, formA(G3, uid, "the editor's copy"));
        seed.accept(conflictId(uid), ADMIN, false, null);
        assertThat(revisions(uid)).containsExactly(
            "0 CREATE UPLOAD", "1 UPDATE EDIT", "2 UPDATE CONFLICT_ACCEPT", "3 UPDATE CONFLICT_ACCEPT");

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "field1 changes again")))).isEqualTo(updated(uid));

        assertThat(revisions(uid)).hasSize(4);
        assertThat(conflicts(uid)).filteredOn(conflict -> "OPEN".equals(conflict.get("state")))
            .singleElement().satisfies(open -> assertThat(open)
                .containsEntry("uploader_user_id", seed.userId(FIELD_1)).containsEntry("base_version", 2L));
    }

    @Test
    void anAdminDeleteIsAServerSideChange() throws Exception {
        String uid = uid("cdAdminDel");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        assertThat(adminDelete(uid).getStatus()).isEqualTo(204);

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).as("unchanged").isEqualTo(updated(uid));
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed on the phone")))).as("changed")
            .isEqualTo(updated(uid));

        assertThat(revisions(uid)).as("no phone copy changes the deleted submission any more")
            .containsExactly("0 CREATE UPLOAD", "1 DELETE ADMIN_DELETE");
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("state", "OPEN").containsEntry("base_version", 0L)
            .as("the delete came after the base: a server-side change, although the submission is deleted now too")
            .containsEntry("cause", "SERVER_SIDE_CHANGE"));
    }

    /**
     * A server-side revision that changed nothing the comparison reads causes no conflict (journal-guards re-check,
     * item 11): one that changed only a form-version label, a label that follows the assignment, or a technical column.
     * A server-side revision counts only if it changed the compared state, so the uploader's unchanged re-send changes
     * nothing and their changed copy applies over it. Read by its command alone, the revision would keep that copy
     * aside.
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "template_version_no = template_version_no + 1",
        "org_unit_name = 'a village renamed on the server'",
        "last_modified_date = last_modified_date - interval '1 day'"})
    void aServerSideRevisionThatChangedNothingComparedCausesNoConflict(String change) throws Exception {
        String uid = uid("cdLabelEd");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        seed.editColumns(uid, ADMIN, change);

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).as("unchanged").isEqualTo(updated(uid));
        assertThat(revisions(uid)).as("nothing written").containsExactly("0 CREATE UPLOAD", "1 UPDATE EDIT");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed on the phone")))).isEqualTo(updated(uid));

        assertThat(storedName(uid)).as("the phone's change applied").isEqualTo("changed on the phone");
        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE EDIT", "2 UPDATE UPLOAD");
        assertThat(conflicts(uid)).isEmpty();
        assertThat(reconciliation(uid)).isEmpty();
    }

    /** The release before the journal deleted it unrecorded; the gap repair recorded a deleted baseline. */
    @Test
    void aDeletedBaselineAfterTheBaseIsAServerSideChange() throws Exception {
        String uid = uid("cdGapDel");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        seed.deletedUnrecorded(uid);

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).as("unchanged").isEqualTo(updated(uid));
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed on the phone")))).isEqualTo(updated(uid));

        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 BASELINE GAP_REPAIR");
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("cause", "SERVER_SIDE_CHANGE").containsEntry("base_version", 0L));
    }

    // ---------------------------------------------------------------- Reference values

    /**
     * After an admin delete a changed copy would be kept aside, but the Reference checks come first, against the copy's
     * own assignment, so their refusals stand as today: an entry twice in a field (E4118) and an entry of another org
     * unit (E4119), for field1, whose base it is, and for an admin, who has none. A copy that passes them is kept aside
     * and creates no entry. Only a copy its uploader may make is kept aside: without edit, a creator's changed copy is
     * refused (E4127), so team one holds edit on FORM_R for this test.
     */
    @Test
    void referenceRefusalsStandBeforeACopyIsKeptAside() throws Exception {
        String uid = uid("cdRefs");
        String reference = version("FORM_R.v1");
        assertThat(answer(upload(G3, FIELD_1, item(G3, uid, FORM_R, reference, ASSIGN_T1_V1,
            households(G3, uid, HOUSE_V1))))).isEqualTo(created(uid));
        assertThat(adminDelete(uid).getStatus()).isEqualTo(204);
        teamOneGrants("""
            [{"form":"a2FormAAAA1","permissions":["ADD_SUBMISSIONS","EDIT_SUBMISSIONS"]},
             {"form":"a2FormRefR1","permissions":["ADD_SUBMISSIONS","EDIT_SUBMISSIONS"]}]""");
        try {
            referenceRefusalsStandForAKeptCopy(uid, reference);
        } finally {
            teamOneGrants(TEAM_ONE_GRANTS);
        }
    }

    private void referenceRefusalsStandForAKeptCopy(String uid, String reference) throws Exception {
        for (String uploader : List.of(FIELD_1, ADMIN)) {
            assertThat(answer(upload(G3, uploader, item(G3, uid, FORM_R, reference, ASSIGN_T1_V1,
                households(G3, uid, HOUSE_V1, HOUSE_V1)))))
                .as(uploader + ", an entry twice in a field")
                .startsWith("200 created=[] updated=[] failed={\"" + uid + "\":\"E4118: ");
            assertThat(answer(upload(G3, uploader, item(G3, uid, FORM_R, reference, ASSIGN_T1_V1,
                households(G3, uid, HOUSE_V2)))))
                .as(uploader + ", an entry of another org unit")
                .startsWith("200 created=[] updated=[] failed={\"" + uid + "\":\"E4119: ");
        }
        assertThat(conflicts(uid)).isEmpty();

        String newHouse = "a2HouseCdK1";
        assertThat(answer(upload(G3, FIELD_1, item(G3, uid, FORM_R, reference, ASSIGN_T1_V1,
            households(G3, uid, HOUSE_V1, newHouse)).definitions(newHouse, "Echo Foxtrot Golf Hotel"))))
            .isEqualTo(updated(uid));
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("cause", "SERVER_SIDE_CHANGE").containsEntry("uploader_user_id", seed.userId(FIELD_1)));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reference_entry WHERE uid = :uid",
            Map.of("uid", newHouse), Integer.class)).as("no entry until the copy is accepted").isZero();
        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 DELETE ADMIN_DELETE");
    }

    private void teamOneGrants(String grants) {
        inTransaction(() -> assertThat(jdbc.update(
            "UPDATE team SET form_permissions = CAST(:grants AS jsonb) WHERE uid = :team",
            Map.of("grants", grants, "team", TEAM_ONE))).isEqualTo(1));
    }

    // ---------------------------------------------------------------- after a move

    /**
     * Moved to team three's village, out of field1's reach: their unchanged re-sends, which the stored-record check
     * refuses today (E4124), are answered updated and write nothing; repeated, they open nothing.
     */
    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Group.class, names = {"G3", "G0"})
    void unchangedReSendsAfterAMoveWriteNothingAndOpenNothing(Group group) throws Exception {
        String uid = uid("cdMvSm" + group.name());
        assertThat(answer(upload(group, FIELD_1, formA(group, uid, "first")))).isEqualTo(created(uid));
        seed.move(uid, ADMIN, ASSIGN_T3_V3);

        for (int i = 0; i < 3; i++) {
            assertThat(answer(upload(group, FIELD_1, formA(group, uid, "first")))).isEqualTo(updated(uid));
        }

        assertThat(revisions(uid)).containsExactly("0 CREATE " + command(group), "1 UPDATE MOVE");
        assertThat(conflicts(uid)).isEmpty();
        assertThat(reconciliation(uid)).isEmpty();
    }

    /** Moved out of field1's reach: a changed copy, refused today with E4124, is kept aside instead. */
    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Group.class, names = {"G3", "G0"})
    void afterAMoveAChangedCopyRefusedForAccessIsKeptAside(Group group) throws Exception {
        String uid = uid("cdMvKp" + group.name());
        assertThat(answer(upload(group, FIELD_1, formA(group, uid, "first")))).isEqualTo(created(uid));
        seed.move(uid, ADMIN, ASSIGN_T3_V3);

        for (int i = 0; i < 2; i++) {
            assertThat(answer(upload(group, FIELD_1, formA(group, uid, "changed on the phone"))))
                .isEqualTo(updated(uid));
        }

        assertThat(revisions(uid)).containsExactly("0 CREATE " + command(group), "1 UPDATE MOVE");
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("state", "OPEN").containsEntry("cause", "SERVER_SIDE_CHANGE")
            .containsEntry("base_version", 0L).containsEntry("rows_lack_ids", group == G0)
            .containsEntry("resend_count", 1));
    }

    /**
     * Moved within field1's reach: an unchanged re-send no longer moves it back, and a changed copy passes the checks
     * and is kept aside, as after any server-side change.
     */
    @Test
    void aMoveWithinTheUploadersReachIsAServerSideChange() throws Exception {
        String uid = uid("cdMvReach");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        seed.move(uid, ADMIN, ASSIGN_T1_V2);

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).as("unchanged").isEqualTo(updated(uid));
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed on the phone")))).isEqualTo(updated(uid));

        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE MOVE");
        assertThat(jdbc.queryForObject("SELECT assignment_uid FROM data_submission WHERE uid = :uid",
            Map.of("uid", uid), String.class)).isEqualTo(ASSIGN_T1_V2);
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("cause", "SERVER_SIDE_CHANGE").containsEntry("base_version", 0L));
    }

    /** After a move, a refusal that is not about access (E4125: field1 may not delete) stays a refusal. */
    @Test
    void afterAMoveAnyOtherRefusalStaysARefusal() throws Exception {
        String uid = uid("cdMvOther");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        seed.move(uid, ADMIN, ASSIGN_T1_V2);
        Item deleting = formA(G3, uid, "first");
        deleting.node.put("deleted", true);

        assertThat(answer(upload(G3, FIELD_1, deleting)))
            .startsWith("200 created=[] updated=[] failed={\"" + uid + "\":\"E4125: ");

        assertThat(conflicts(uid)).isEmpty();
        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE MOVE");
    }

    /** Without a move since the base, an access refusal (E4114: a copy naming team three's village) stands. */
    @Test
    void withoutAMoveAnAccessRefusalStaysARefusal() throws Exception {
        String uid = uid("cdNoMove");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        seed.edit(uid, ADMIN, "edited on the server");
        Item elsewhere = item(G3, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T3_V3,
            ordinary(G3, uid, "changed on the phone", "r1", "s1", 1));

        assertThat(answer(upload(G3, FIELD_1, elsewhere)))
            .startsWith("200 created=[] updated=[] failed={\"" + uid + "\":\"E4114: ");

        assertThat(conflicts(uid)).isEmpty();
        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE EDIT");
    }

    // ---------------------------------------------------------------- deleted submissions

    /**
     * Under 6.5.6 a re-send onto a deleted submission wrote an UPLOAD revision onto it, which gives the phone a base
     * that hides the delete. A changed copy of a submission deleted now is kept aside whatever the base. Here the base
     * is the head: no server-side change came after it, so the cause recorded is the delete alone.
     */
    @Test
    void aChangedCopyOfADeletedSubmissionIsKeptAsideWhateverTheBase() throws Exception {
        String uid = uid("cdDelBase");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        assertThat(adminDelete(uid).getStatus()).isEqualTo(204);
        seed.uploadOntoDeleted(uid, FIELD_1, "UPLOAD", "re-sent onto the deleted record");

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed after")))).isEqualTo(updated(uid));

        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 DELETE ADMIN_DELETE", "2 UPDATE UPLOAD");
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("state", "OPEN").containsEntry("cause", "SUBMISSION_DELETED")
            .containsEntry("base_version", 2L));
    }

    /**
     * The phone's own delete (the deleter's team may delete) is the uploader's base, a deleted state, with no
     * server-side change after it. A changed copy of the submission, deleted now, is kept aside, and the cause recorded
     * is the delete alone: no one changed anything on the server.
     */
    @Test
    void aChangedCopyAfterThePhonesOwnDeleteRecordsTheSubmissionDeleted() throws Exception {
        String uid = uid("cdOwnDel");
        assertThat(answer(upload(G3, DELETER, deleterCopy(uid, "first", false)))).isEqualTo(created(uid));
        assertThat(answer(upload(G3, DELETER, deleterCopy(uid, "first", true)))).isEqualTo(updated(uid));

        assertThat(answer(upload(G3, DELETER, deleterCopy(uid, "changed on the phone", false))))
            .isEqualTo(updated(uid));

        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 DELETE UPLOAD");
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("state", "OPEN").containsEntry("cause", "SUBMISSION_DELETED")
            .containsEntry("base_version", 1L).containsEntry("uploader_user_id", seed.userId(DELETER)));
    }

    /**
     * An unchanged copy, equal to the uploader's base version's state, still changes nothing after the submission was
     * deleted, however often it is sent.
     */
    @Test
    void unchangedReSendsOfADeletedSubmissionWriteNothing() throws Exception {
        String uid = uid("cdDelSame");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        assertThat(adminDelete(uid).getStatus()).isEqualTo(204);

        for (int i = 0; i < 3; i++) {
            assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(updated(uid));
        }

        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 DELETE ADMIN_DELETE");
        assertThat(conflicts(uid)).isEmpty();
    }

    /**
     * Apps 5.2 and 5.3 after a re-send 6.5.6 wrote onto the deleted submission: the same copy again, rows without ids
     * and deleted false as phones send it, differs from that deleted base, so it no longer writes a revision with new
     * row ids each time. It is kept aside once, then only counted.
     */
    @Test
    void g0ReSendsOfADeletedSubmissionAreKeptAsideOnceThenCounted() throws Exception {
        String uid = uid("cdDelG0");
        assertThat(answer(upload(G0, FIELD_1, formA(G0, uid, "first")))).isEqualTo(created(uid));
        assertThat(adminDelete(uid).getStatus()).isEqualTo(204);
        seed.uploadOntoDeleted(uid, FIELD_1, "LEGACY_UPLOAD", "re-sent onto the deleted record");

        for (int i = 0; i < 3; i++) {
            assertThat(answer(upload(G0, FIELD_1, formA(G0, uid, "re-sent onto the deleted record"))))
                .isEqualTo(updated(uid));
        }

        assertThat(revisions(uid))
            .containsExactly("0 CREATE LEGACY_UPLOAD", "1 DELETE ADMIN_DELETE", "2 UPDATE LEGACY_UPLOAD");
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("state", "OPEN").containsEntry("rows_lack_ids", true).containsEntry("resend_count", 2)
            .containsEntry("base_version", 2L).containsEntry("cause", "SUBMISSION_DELETED"));
    }

    // ---------------------------------------------------------------- deleted before the journal

    /**
     * Deleted before the journal began, its first revision a deleted baseline, which is a server-side change for every
     * uploader: a changed copy from its creator is kept aside instead of landing on the deleted submission.
     */
    @Test
    void aChangedCopyOfASubmissionDeletedBeforeTheJournalIsKeptAside() throws Exception {
        String uid = uid("cdPreDel");
        seed.storedBeforeTheJournal(uid, FIELD_1, ASSIGN_T1_V1, version("FORM_A.v1"),
            formA(G3, uid, "first").node.get("formData").toString(), true);

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed on the phone")))).isEqualTo(updated(uid));

        assertThat(revisions(uid)).containsExactly("3 BASELINE MIGRATION");
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("cause", "SERVER_SIDE_CHANGE").containsEntry("base_version", 3L));
    }

    /**
     * Apps 5.2 and 5.3 re-send it unchanged, rows without ids: today each re-send wrote a revision with new row ids.
     * The first is kept aside, and the next ones only count on the open conflict.
     */
    @Test
    void unchangedG0ReSendsOfASubmissionDeletedBeforeTheJournalOnlyCount() throws Exception {
        String uid = uid("cdPreDelG0");
        seed.storedBeforeTheJournal(uid, FIELD_1, ASSIGN_T1_V1, version("FORM_A.v1"),
            formA(G1, uid, "first").node.get("formData").toString(), true);

        for (int i = 0; i < 3; i++) {
            assertThat(answer(upload(G0, FIELD_1, formA(G0, uid, "first")))).isEqualTo(updated(uid));
        }

        assertThat(revisions(uid)).containsExactly("3 BASELINE MIGRATION");
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("state", "OPEN").containsEntry("rows_lack_ids", true).containsEntry("resend_count", 2)
            .containsEntry("version", 0L).as("a deleted baseline is a server-side change")
            .containsEntry("cause", "SERVER_SIDE_CHANGE"));
    }

    // ---------------------------------------------------------------- other uploaders

    /**
     * A submission older than the journal, made by field2: field1 (same team, no edit-from-users) has no base of
     * their own, so the upload checks run first and refuse the copy as today; it never enters the queue, even after a
     * server-side change. Its creator's baseline is their base.
     */
    @Test
    void aForeignUploadersCopyOfASubmissionOlderThanTheJournalIsRefusedAsTodayAndNeverQueued() throws Exception {
        String uid = uid("cdForeign");
        seed.storedBeforeTheJournal(uid, FIELD_2, ASSIGN_T1_V1, version("FORM_A.v1"),
            formA(G3, uid, "first").node.get("formData").toString());
        seed.edit(uid, ADMIN, "edited on the server");

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed by another user"))))
            .startsWith("200 created=[] updated=[] failed={\"" + uid + "\":\"E4126: ");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "edited on the server"))))
            .as("refused before any shortcut, though equal to the current state")
            .startsWith("200 created=[] updated=[] failed={\"" + uid + "\":\"E4126: ");
        assertThat(conflicts(uid)).isEmpty();

        assertThat(answer(upload(G3, FIELD_2, formA(G3, uid, "first")))).as("the creator, unchanged")
            .isEqualTo(updated(uid));
        assertThat(answer(upload(G3, FIELD_2, formA(G3, uid, "changed by the creator"))))
            .isEqualTo(updated(uid));
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("uploader_user_id", seed.userId(FIELD_2)).containsEntry("base_version", 3L));
        assertThat(revisions(uid)).containsExactly("3 BASELINE MIGRATION", "4 UPDATE EDIT");
    }

    /**
     * The creator is known by id, and by login only where a submission has no creator id (the test above). Two
     * submissions older than the journal, made by field2: one under a login no one has now, as after a rename, still
     * gives field2 its baseline; the other, whose stored login is field1's, is still another user's to field1.
     */
    @Test
    void theCreatorIsKnownByIdWhateverTheStoredLoginSays() throws Exception {
        String renamed = uid("cdRenamed");
        String misnamed = uid("cdMisnamed");
        for (String uid : List.of(renamed, misnamed)) {
            seed.storedBeforeTheJournal(uid, FIELD_2, ASSIGN_T1_V1, version("FORM_A.v1"),
                formA(G3, uid, "first").node.get("formData").toString());
            seed.edit(uid, ADMIN, "edited on the server");
        }
        inTransaction(() -> {
            jdbc.update("UPDATE data_submission SET created_by = 'a2-renamed-away', created_by_user_id = :id"
                + " WHERE uid = :uid", Map.of("id", seed.userId(FIELD_2), "uid", renamed));
            jdbc.update("UPDATE data_submission SET created_by = :login, created_by_user_id = :id WHERE uid = :uid",
                Map.of("login", FIELD_1, "id", seed.userId(FIELD_2), "uid", misnamed));
        });

        assertThat(answer(upload(G3, FIELD_2, formA(G3, renamed, "changed by the creator"))))
            .isEqualTo(updated(renamed));
        assertThat(conflicts(renamed)).as("kept aside against the creator's baseline").singleElement()
            .satisfies(conflict -> assertThat(conflict)
                .containsEntry("uploader_user_id", seed.userId(FIELD_2)).containsEntry("base_version", 3L));

        assertThat(answer(upload(G3, FIELD_1, formA(G3, misnamed, "changed by another user"))))
            .startsWith("200 created=[] updated=[] failed={\"" + misnamed + "\":\"E4126: ");
        assertThat(conflicts(misnamed)).isEmpty();
    }

    /**
     * The editor may change team one's submissions: authorized, with no base of their own, their base is the first
     * revision.
     */
    @Test
    void anAuthorizedUploaderWithoutABaseOfTheirOwnTakesTheFirstRevision() throws Exception {
        String quiet = uid("cdEdQuiet");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, quiet, "first")))).isEqualTo(created(quiet));
        assertThat(answer(upload(G3, EDITOR, formA(G3, quiet, "the editor's copy")))).isEqualTo(updated(quiet));
        assertThat(revisions(quiet)).as("saved as today").containsExactly("0 CREATE UPLOAD", "1 UPDATE UPLOAD");

        String edited = uid("cdEdEdited");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, edited, "first")))).isEqualTo(created(edited));
        seed.edit(edited, ADMIN, "edited on the server");
        assertThat(answer(upload(G3, EDITOR, formA(G3, edited, "the editor's copy")))).isEqualTo(updated(edited));
        assertThat(revisions(edited)).containsExactly("0 CREATE UPLOAD", "1 UPDATE EDIT");
        assertThat(conflicts(edited)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("uploader_user_id", seed.userId(EDITOR)).containsEntry("base_version", 0L));
    }

    /**
     * The editor has no base of their own: their copy equal to the first revision's state is not an unchanged re-send
     * of theirs. After the creator changed the submission, and with no server-side change, it applies as today.
     */
    @Test
    void anAuthorizedUploadersCopyEqualToTheFirstRevisionAppliesAsTodayWithoutAServerSideChange() throws Exception {
        String uid = uid("cdEdFirst");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed by the creator")))).isEqualTo(updated(uid));

        assertThat(answer(upload(G3, EDITOR, formA(G3, uid, "first")))).isEqualTo(updated(uid));

        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE UPLOAD", "2 UPDATE UPLOAD");
        assertThat(jdbc.queryForObject("SELECT form_data #>> '{main,a2_name}' FROM data_submission WHERE uid = :uid",
            Map.of("uid", uid), String.class)).isEqualTo("first");
        assertThat(conflicts(uid)).isEmpty();
    }

    /** The same copy after a server-side change since the first revision is kept aside, with that revision as base. */
    @Test
    void anAuthorizedUploadersCopyEqualToTheFirstRevisionIsKeptAsideAfterAServerSideChange() throws Exception {
        String uid = uid("cdEdFirsK");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        seed.edit(uid, ADMIN, "edited on the server");

        assertThat(answer(upload(G3, EDITOR, formA(G3, uid, "first")))).isEqualTo(updated(uid));

        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE EDIT");
        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("uploader_user_id", seed.userId(EDITOR)).containsEntry("base_version", 0L)
            .containsEntry("cause", "SERVER_SIDE_CHANGE"));
    }

    // ---------------------------------------------------------------- what changes from the goldens, by design

    /**
     * Goldens W1-06 and J-09, switched on: an unchanged re-send after the village was renamed writes nothing, so the
     * org-unit name the submission copied is not refreshed. Switched off, the re-send writes an UPDATE carrying the new
     * name. The labels follow the assignment and are not compared (spec §7, the comparison).
     */
    @Test
    void anUnchangedReSendAfterARenameWritesNothingSoTheCopiedNameStays() throws Exception {
        String uid = uid("cdRename");
        try {
            assertThat(answer(upload(G3, FIELD_1, onVillage5(uid, "first")))).isEqualTo(created(uid));
            inTransaction(() -> jdbc.update("UPDATE org_unit SET name = :name WHERE uid = :uid",
                Map.of("name", "a2 village 5 renamed", "uid", VILLAGE_5)));

            assertThat(answer(upload(G3, FIELD_1, onVillage5(uid, "first")))).isEqualTo(updated(uid));

            assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD");
            assertThat(jdbc.queryForObject("SELECT org_unit_name FROM data_submission WHERE uid = :uid",
                Map.of("uid", uid), String.class)).as("the copied name").isEqualTo(VILLAGE_5_NAME);
            assertThat(conflicts(uid)).isEmpty();
        } finally {
            inTransaction(() -> jdbc.update("UPDATE org_unit SET name = :name WHERE uid = :uid",
                Map.of("name", VILLAGE_5_NAME, "uid", VILLAGE_5)));
        }
    }

    /**
     * Goldens W1-17 and W3-11, switched on: another uploader's plain upload, here the admin's v1 re-send on the legacy
     * route, is no server-side change (spec §7, step 4). Afterwards the phone's unchanged copy writes nothing, so the
     * admin's correction stays; its changed copy applies over the correction, with no conflict.
     */
    @Test
    void afterTheAdminsReSendTheUnchangedCopyWritesNothingAndAChangedCopyApplies() throws Exception {
        String uid = uid("cdAdmReSend");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        assertThat(answer(upload(G1, ADMIN, formA(G1, uid, "corrected on the server")))).isEqualTo(updated(uid));
        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE LEGACY_UPLOAD");

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).as("unchanged").isEqualTo(updated(uid));
        assertThat(revisions(uid)).hasSize(2);
        assertThat(storedName(uid)).isEqualTo("corrected on the server");

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed on the phone")))).as("changed")
            .isEqualTo(updated(uid));
        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE LEGACY_UPLOAD", "2 UPDATE UPLOAD");
        assertThat(storedName(uid)).isEqualTo("changed on the phone");
        assertThat(conflicts(uid)).isEmpty();
    }

    /**
     * Moved out of field1's reach: a second changed copy, refused for access like the first, is kept aside too and
     * replaces the open conflict's copy, so the conflict holds the newest copy. Moved within reach: a copy refused
     * outright (E4125, field1 may not delete) replaces nothing.
     */
    @Test
    void aCopyKeptAsideOnRefusalReplacesTheOpenConflictsCopyAndACopyRefusedOutrightNever() throws Exception {
        String out = uid("cdMvRepl");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, out, "first")))).isEqualTo(created(out));
        seed.move(out, ADMIN, ASSIGN_T3_V3);
        assertThat(answer(upload(G3, FIELD_1, formA(G3, out, "changed on the phone")))).isEqualTo(updated(out));
        assertThat(answer(upload(G3, FIELD_1, formA(G3, out, "changed again")))).isEqualTo(updated(out));

        assertThat(conflicts(out)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("state", "OPEN").containsEntry("version", 1L).containsEntry("resend_count", 1)
            .containsEntry("cause", "SERVER_SIDE_CHANGE").containsEntry("base_version", 0L));
        assertThat(keptName(out)).isEqualTo("changed again");
        assertThat(revisions(out)).containsExactly("0 CREATE UPLOAD", "1 UPDATE MOVE");

        String within = uid("cdMvRefused");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, within, "first")))).isEqualTo(created(within));
        seed.move(within, ADMIN, ASSIGN_T1_V2);
        assertThat(answer(upload(G3, FIELD_1, formA(G3, within, "changed on the phone")))).isEqualTo(updated(within));
        Item deleting = formA(G3, within, "deleted on the phone");
        deleting.node.put("deleted", true);

        assertThat(answer(upload(G3, FIELD_1, deleting)))
            .startsWith("200 created=[] updated=[] failed={\"" + within + "\":\"E4125: ");

        assertThat(conflicts(within)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("state", "OPEN").containsEntry("version", 0L).containsEntry("resend_count", 0));
        assertThat(keptName(within)).isEqualTo("changed on the phone");
        assertThat(revisions(within)).containsExactly("0 CREATE UPLOAD", "1 UPDATE MOVE");
    }

    // ---------------------------------------------------------------- never fail, and what is not detected

    /**
     * Detection's read fails in the database, which aborts the transaction: its savepoint is rolled back, the copy is
     * kept aside with DETECTION_ERROR and the tag it was given, the item is answered updated, and the conflict
     * commits.
     */
    @Test
    void aDetectionErrorKeepsTheCopyAsideAndNeverFailsTheItem() throws Exception {
        String uid = uid("cdError");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        doAnswer(invocation -> jdbc.getJdbcTemplate().queryForObject("SELECT 1 / 0", Integer.class))
            .when(journalReader).revisions(anyString());

        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "changed on the phone")))).isEqualTo(updated(uid));

        assertThat(conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("cause", "DETECTION_ERROR").containsEntry("state", "OPEN")
            .containsEntry("base_version", null).containsEntry("rows_lack_ids", false));
        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD");
    }

    @Test
    void practiceUploadsAreNotDetected() throws Exception {
        String uid = uid("cdPractice");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        seed.edit(uid, ADMIN, "edited on the server");

        MockHttpServletRequestBuilder practice = post(A2Payloads.BULK_PRACTICE)
            .contentType(MediaType.APPLICATION_JSON)
            .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, FIELD_1))
            .content(json.writeValueAsString(A2Payloads.body(formA(G3, uid, "changed in practice"))));
        G3.headers().forEach(practice::header);
        assertThat(answer(mvc.perform(practice).andReturn().getResponse())).isEqualTo(updated(uid));

        assertThat(conflicts(uid)).isEmpty();
        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE EDIT");
    }

    // ---------------------------------------------------------------- held releases

    /**
     * A held release only ever creates its submission, and detection never reads it: after the uid became real data and
     * the server changed it, the older held copy is superseded and writes nothing, the switch on as off.
     */
    @Test
    void aHeldReleaseAfterAServerSideChangeIsSupersededAndWritesNothing() throws Exception {
        String uid = uid("cdRelease");
        goLiveRules.put(A2Seed.ACTIVITY, null, null, Instant.parse("2099-01-01T00:00:00Z"), null, "a2-test");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "held before go-live")))).isEqualTo(created(uid));
        assertThat(revisions(uid)).as("held, not real data").isEmpty();
        inTransaction(() -> jdbc.update("DELETE FROM go_live_rule WHERE activity_uid = :activity",
            Map.of("activity", A2Seed.ACTIVITY)));
        assertThat(answer(upload(G3, FIELD_1, formA(G3, uid, "first")))).isEqualTo(created(uid));
        seed.edit(uid, ADMIN, "edited on the server");

        MockHttpServletResponse release = mvc.perform(post("/api/v1/admin/heldSubmissions/release")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, ADMIN))
                .content("{\"uids\": [\"" + uid + "\"]}"))
            .andReturn().getResponse();

        assertThat(release.getStatus()).isEqualTo(200);
        JsonNode outcome = json.readTree(release.getContentAsString(StandardCharsets.UTF_8));
        assertThat(outcome.path("superseded").toString()).isEqualTo("[\"" + uid + "\"]");
        assertThat(outcome.path("released").toString()).isEqualTo("[]");
        assertThat(revisions(uid)).containsExactly("0 CREATE UPLOAD", "1 UPDATE EDIT");
        assertThat(conflicts(uid)).isEmpty();
    }

    // ---------------------------------------------------------------- the staging rehearsal

    /**
     * The staging rehearsal ({@link ConflictRehearsal}) on these scenarios' kind of data, through its own connections:
     * copies uploaded in three app generations' shapes, one changed by the editor, one changed in {@code _status}
     * alone, one older than the journal, and some changed on the server since. Re-sent unchanged, none is kept aside
     * and none fails; every changed copy after a seeded server-side change is kept aside, tagged when its rows lack
     * ids; the change of {@code _status} alone is found; the report holds counts only, and the database is left as it
     * was.
     */
    @Test
    @Timeout(120)
    void theRehearsalFindsNoConflictInUnchangedReSendsAndKeepsEveryChangedCopyAside() throws Exception {
        String value = "rhValue";
        for (Group group : List.of(G3, G1, G0)) {
            String uid = uid("rh" + group.name());
            assertThat(answer(upload(group, FIELD_1, formA(group, uid, value)))).isEqualTo(created(uid));
        }
        String edited = uid("rhEdited");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, edited, value)))).isEqualTo(created(edited));
        seed.edit(edited, ADMIN, value + " on the server");
        String moved = uid("rhMoved");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, moved, value)))).isEqualTo(created(moved));
        seed.move(moved, ADMIN, ASSIGN_T3_V3);
        String deleted = uid("rhDeleted");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, deleted, value)))).isEqualTo(created(deleted));
        assertThat(adminDelete(deleted).getStatus()).isEqualTo(204);
        String byEditor = uid("rhEditor");
        assertThat(answer(upload(G3, FIELD_1, formA(G3, byEditor, value)))).isEqualTo(created(byEditor));
        assertThat(answer(upload(G3, EDITOR, formA(G3, byEditor, value + " by the editor"))))
            .isEqualTo(updated(byEditor));
        String status = uid("rhStatus");
        Item before = formA(G3, status, value);
        ((ObjectNode) before.node.get("formData")).put("_status", "rhStatusOne");
        Item after = formA(G3, status, value);
        ((ObjectNode) after.node.get("formData")).put("_status", "rhStatusTwo");
        assertThat(answer(upload(G3, FIELD_1, before))).isEqualTo(created(status));
        assertThat(answer(upload(G3, FIELD_1, after))).isEqualTo(updated(status));
        String older = uid("rhOlder");
        seed.storedBeforeTheJournal(older, FIELD_2, ASSIGN_T1_V1, version("FORM_A.v1"),
            formA(G3, older, value).node.get("formData").toString());
        String footprint = footprint();

        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
        String database = jdbc.getJdbcTemplate().queryForObject("SELECT current_database()", String.class);
        try (ConflictRehearsal elsewhere = new ConflictRehearsal(new ConflictRehearsal.Settings(pool.getJdbcUrl(),
            pool.getUsername(), pool.getPassword(), "another_database", null, 100, 2, "s2", "a2rh%"))) {
            assertThatThrownBy(elsewhere::run).as("connected to another database than the one named")
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not to another_database");
        }
        List<String> report;
        try (ConflictRehearsal rehearsal = new ConflictRehearsal(new ConflictRehearsal.Settings(pool.getJdbcUrl(),
            pool.getUsername(), pool.getPassword(), database, null, 100, 2, "s2", "a2rh%"))) {
            report = rehearsal.run();

            assertThat(rehearsal.unchanged.sorted()).as("nine copies, two shapes each, one deleted").containsOnly(
                Map.entry("apps 6.0 and later (rows with ids), live submission, own base, changes nothing, "
                    + "before the checks", 8L),
                Map.entry("apps 6.0 and later (rows with ids), deleted submission, own base, changes nothing, "
                    + "before the checks", 1L),
                Map.entry("apps 5.2 and 5.3 (rows without ids), live submission, own base, changes nothing, "
                    + "before the checks", 8L),
                Map.entry("apps 5.2 and 5.3 (rows without ids), deleted submission, own base, changes nothing, "
                    + "before the checks", 1L));
            assertThat(rehearsal.unchangedConflicts()).isZero();
            assertThat(rehearsal.unchangedFailures()).isZero();
            assertThat(rehearsal.holders.sorted()).containsOnly(Map.entry("creator", 1L), Map.entry("upload", 8L));

            assertThat(rehearsal.changedNotKeptAside()).isZero();
            // Which holder each kind meets depends on the sample's order, by ids made at random: nine submissions
            // take each of the four kinds at least once, a delete on the deleted one being seeded as an edit.
            Set<String> outcomes = rehearsal.changed.sorted().keySet();
            for (String kind : List.of("EDIT", "MOVE", "DELETE", "ADMIN_DELETE")) {
                assertThat(outcomes).as(kind + ", rows with ids").anyMatch(key -> key.startsWith(kind
                    + ", apps 6.0 and later (rows with ids), ") && key.endsWith("kept aside, SERVER_SIDE_CHANGE"));
                assertThat(outcomes).as(kind + ", rows without ids").anyMatch(key -> key.startsWith(kind
                    + ", apps 5.2 and 5.3 (rows without ids), ") && key.endsWith("SERVER_SIDE_CHANGE, rows lack ids"));
            }
            assertThat(outcomes).as("a move refused for access").anyMatch(key -> key.startsWith("MOVE, ")
                && key.contains("refused for access (E4124), kept aside, SERVER_SIDE_CHANGE"));
            assertThat(rehearsal.changed.sum("")).isGreaterThanOrEqualTo(18);

            assertThat(rehearsal.status.get("history: consecutive states, only _status differs")).isEqualTo(1);
            assertThat(rehearsal.status.get("history: submissions whose latest change differs only in _status"))
                .isEqualTo(1);
            assertThat(rehearsal.status.get("heads with a top-level _status")).isEqualTo(1);
            assertThat(rehearsal.status.get("heads whose re-sent copy differs from the stored document only in "
                + "_status")).isZero();
        }
        assertThat(String.join("\n", report)).as("counts only")
            .doesNotContain("a2rh", "a2-", value, "rhStatus");
        assertThat(footprint()).as("the database is as it was").isEqualTo(footprint);
    }

    /** What the rehearsal could change: its scope's rows and versions, revisions, outbox rows and conflicts. */
    private String footprint() {
        return jdbc.queryForObject("""
                SELECT count(*) || ' rows, versions ' || coalesce(sum(s.lock_version), 0) || ', deleted '
                       || count(*) FILTER (WHERE s.deleted) || ', documents ' || md5(string_agg(s.form_data::text,
                       '|' ORDER BY s.id)) || ', revisions '
                       || (SELECT count(*) FROM journal.submission_revision r WHERE r.submission_id IN
                              (SELECT id FROM data_submission WHERE uid LIKE 'a2rh%')) || ', outbox '
                       || (SELECT count(*) FROM outbox WHERE submission_uid LIKE 'a2rh%') || ', conflicts '
                       || (SELECT count(*) FROM submission_review.conflict c WHERE c.submission_id IN
                              (SELECT id FROM data_submission WHERE uid LIKE 'a2rh%'))
                FROM data_submission s WHERE s.uid LIKE 'a2rh%'""",
            Map.of(), String.class);
    }

    // ---------------------------------------------------------------- helpers

    private static Item formA(Group group, String uid, String name) {
        return item(group, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T1_V1, ordinary(group, uid, name, "r1", "s1", 1));
    }

    /** Field1's copy on village 5, the village a test renames. */
    private static Item onVillage5(String uid, String name) {
        return item(G3, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T1_V5, ordinary(G3, uid, name, "r1", "s1", 1));
    }

    /** The top-level name the stored submission holds. */
    private String storedName(String uid) {
        return jdbc.queryForObject("SELECT form_data->'main'->>'a2_name' FROM data_submission WHERE uid = :uid",
            Map.of("uid", uid), String.class);
    }

    /** The deleter's copy on team five's assignment, deleted or not. */
    private static Item deleterCopy(String uid, String name, boolean deleted) {
        Item copy = item(G3, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T5_V1, ordinary(G3, uid, name, "r1", "s1", 1));
        copy.node.put("deleted", deleted);
        return copy;
    }

    private static String command(Group group) {
        return group.versioned() ? "UPLOAD" : "LEGACY_UPLOAD";
    }

    private MockHttpServletResponse upload(Group group, String login, Item... items) throws Exception {
        MockHttpServletRequestBuilder request = post(group.route())
            .contentType(MediaType.APPLICATION_JSON)
            .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, login))
            .content(json.writeValueAsString(A2Payloads.body(items)));
        group.headers().forEach(request::header);
        return mvc.perform(request).andReturn().getResponse();
    }

    private MockHttpServletResponse adminDelete(String uid) throws Exception {
        return mvc.perform(delete("/api/v1/dataSubmission/" + uid)
                .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, ADMIN)))
            .andReturn().getResponse();
    }

    /** What the phone applies: the status and the three lists. */
    private String answer(MockHttpServletResponse response) throws Exception {
        JsonNode answer = json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
        return response.getStatus() + " created=" + answer.path("created") + " updated=" + answer.path("updated")
            + " failed=" + answer.path("failed");
    }

    private static String created(String uid) {
        return "200 created=[\"" + uid + "\"] updated=[] failed={}";
    }

    private static String updated(String uid) {
        return "200 created=[] updated=[\"" + uid + "\"] failed={}";
    }

    private List<String> revisions(String uid) {
        return jdbc.query("""
                SELECT r.version, r.kind, r.command FROM journal.submission_revision r
                JOIN data_submission s ON s.id = r.submission_id
                WHERE s.uid = :uid ORDER BY r.version""",
            Map.of("uid", uid),
            (result, n) -> result.getLong("version") + " " + result.getString("kind") + " "
                + result.getString("command"));
    }

    private List<Map<String, Object>> conflicts(String uid) {
        return jdbc.queryForList("""
                SELECT c.* FROM submission_review.conflict c JOIN data_submission s ON s.id = c.submission_id
                WHERE s.uid = :uid ORDER BY c.first_received_at, c.id""",
            Map.of("uid", uid));
    }

    /** The top-level name in the uploader's open conflict's copy: which copy it keeps. */
    private String keptName(String uid) throws Exception {
        Map<String, Object> open = conflicts(uid).stream().filter(conflict -> "OPEN".equals(conflict.get("state")))
            .findFirst().orElseThrow();
        return json.readTree(open.get("phone_copy").toString()).at("/formData/main/a2_name").asText();
    }

    private String conflictId(String uid) {
        return (String) conflicts(uid).stream().filter(conflict -> "OPEN".equals(conflict.get("state")))
            .findFirst().orElseThrow().get("id");
    }

    private List<String> reconciliation(String uid) {
        return JournalReconciliation.findings(jdbc, "s.uid = :uid", Map.of("uid", uid));
    }
}
