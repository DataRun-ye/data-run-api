package org.nmcpye.datarun.characterization.a2;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.characterization.a2.A2Payloads.Group;
import org.nmcpye.datarun.characterization.a2.A2Payloads.Item;
import org.nmcpye.datarun.common.EntitySaveSummaryVM;
import org.nmcpye.datarun.jpa.accessfilter.AssignmentFormAccessService;
import org.nmcpye.datarun.jpa.assignment.repository.AssignmentLock;
import org.nmcpye.datarun.jpa.assignment.repository.AssignmentRepository;
import org.nmcpye.datarun.jpa.datasubmission.command.SubmissionActor;
import org.nmcpye.datarun.jpa.datasubmission.command.SubmissionCommand;
import org.nmcpye.datarun.jpa.datasubmission.command.SubmissionCommandService;
import org.nmcpye.datarun.jpa.datasubmission.command.SubmissionLock;
import org.nmcpye.datarun.jpa.datasubmission.command.SubmissionUploads;
import org.nmcpye.datarun.jpa.datasubmission.conflict.ConflictDetection;
import org.nmcpye.datarun.jpa.datasubmission.repository.DataSubmissionRepository;
import org.nmcpye.datarun.jpa.datasubmission.service.DataSubmissionService;
import org.nmcpye.datarun.jpa.datasubmission.validation.StoredSubmissionGuard;
import org.nmcpye.datarun.jpa.datatemplate.service.TemplateVersionResolver;
import org.nmcpye.datarun.jpa.intake.HeldSubmissionRepository;
import org.nmcpye.datarun.jpa.intake.HoldOutcome;
import org.nmcpye.datarun.jpa.intake.IntakeDecision;
import org.nmcpye.datarun.jpa.intake.IntakeMode;
import org.nmcpye.datarun.jpa.intake.SubmissionIntake;
import org.nmcpye.datarun.jpa.reference.ReferenceSubmissionResolver;
import org.nmcpye.datarun.security.CurrentUserDetails;
import org.nmcpye.datarun.security.DomainUserDetailsService;
import org.nmcpye.datarun.web.rest.v1.datasubmission.dto.DataSubmissionUploadV1Dto;
import org.nmcpye.datarun.web.rest.v1.datasubmission.mapper.DataSubmissionUploadV1Mapper;
import org.nmcpye.datarun.web.rest.v1.intake.HeldDecisionRequest;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.BULK_PRACTICE;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G0;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G1;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G3;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.item;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.ordinary;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.uid;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ADMIN;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T1_V1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T3_V3;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T5_V1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.DELETER;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_2;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_3;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FORM_A;
import static org.nmcpye.datarun.characterization.a2.A2Seed.VILLAGE_3;
import static org.nmcpye.datarun.characterization.a2.A2Seed.version;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * An upload of a stored record by its creator, who lacks {@code edit} on it, through the production filter chain with
 * real tokens: a copy whose content the person did not change ({@code SubmissionChange.changesContent}: the values
 * entered, the assignment and the status; not what the server fills in) is answered {@code updated} and writes nothing;
 * a copy whose content changed is refused for that item (E4127), and nothing of it is stored: not the record, not the
 * journal, not the held-upload store. A new record, a holder of {@code edit}, an administrator and another user's
 * record (E4126) keep their rules.
 * Both upload routes behave the same. Team three (field3) holds only {@code ADD_SUBMISSIONS}; team five (the deleter)
 * holds add, edit and delete. Not a golden: it reuses the A2 seed, and reruns the goldens' re-sends, which team one
 * makes with edit, by a creator who may only add.
 */
class ChangeWithoutEditIT extends A2GoldenSupport {

    @Autowired
    private HeldSubmissionRepository held;

    @Autowired
    private DataSubmissionRepository submissions;

    @Autowired
    private DomainUserDetailsService users;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SubmissionCommandService commands;

    @Autowired
    private DataSubmissionService submissionService;

    @Autowired
    private DataSubmissionUploadV1Mapper uploadMapper;

    @Autowired
    private AssignmentRepository assignments;

    @Autowired
    private AssignmentFormAccessService formAccess;

    @Autowired
    private TemplateVersionResolver templateVersions;

    @Autowired
    private ReferenceSubmissionResolver references;

    @Autowired
    private StoredSubmissionGuard storedSubmissionGuard;

    @Autowired
    private SubmissionLock submissionLock;

    @Autowired
    private AssignmentLock assignmentLock;

    @Autowired
    private ConflictDetection conflictDetection;

    /** What the phone shows for the refused item: plain words, no uid. */
    private static final String REFUSAL = "E4127: This record was already received. Your change was not saved. "
        + "Ask your supervisor to correct it.";
    private static final String HELD_ROUTE = "/api/v1/admin/heldSubmissions";
    private static final String FUTURE = "2099-01-01T00:00:00Z";
    /** A second assignment of team three, in village 1, with FORM_A: the target of a move. */
    private static final String MOVE_TARGET = "a2AssignT3m";

    @Test
    void aNewRecordIsCreatedAsBefore() throws Exception {
        String uid = uid("cwe01");

        JsonNode answer = upload(G3, FIELD_3, first(G3, uid));

        assertThat(answer.path("created")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(answer.path("failed").size()).isZero();
        assertThat(lockVersion(uid)).isZero();
        assertThat(revisions(uid)).isEqualTo(1);
    }

    @Test
    void anIdenticalResendIsAnsweredUpdatedAndWritesNothing() throws Exception {
        String uid = uid("cwe02");
        upload(G3, FIELD_3, first(G3, uid));
        String document = document(uid);

        JsonNode answer = upload(G3, FIELD_3, first(G3, uid));

        assertThat(answer.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(answer.path("failed").size()).isZero();
        assertThat(lockVersion(uid)).as("no new revision").isZero();
        assertThat(revisions(uid)).isEqualTo(1);
        assertThat(outboxRows(uid)).isEqualTo(1);
        assertThat(document(uid)).isEqualTo(document);
        assertThat(heldRows(uid)).isZero();
    }

    /**
     * A copy whose rows' structure keys differ (other row ids, so other parent ids) carries the same values: the
     * person changed nothing. Answered {@code updated}, and nothing is written: the stored rows are not rewritten.
     */
    @Test
    void aCopyThatDiffersOnlyInItsRowsStructureKeysIsAnsweredUpdatedAndWritesNothing() throws Exception {
        String uid = uid("cwe03");
        upload(G3, FIELD_3, first(G3, uid));
        String document = document(uid);
        Item renumbered = item(G3, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T3_V3,
            ordinary(G3, uid, "first", "r1", "s1", 7));

        JsonNode answer = upload(G3, FIELD_3, renumbered);

        assertAnsweredUpdatedAndNothingWritten(answer, uid, document);
    }

    @Test
    void aChangedResendWithoutEditIsRefusedAndNothingOfItIsStored() throws Exception {
        String uid = uid("cwe04");
        upload(G3, FIELD_3, first(G3, uid));
        String document = document(uid);

        JsonNode answer = upload(G3, FIELD_3, changed(G3, uid, "second"));

        assertThat(answer.path("failed").path(uid).asText()).isEqualTo(REFUSAL);
        assertThat(answer.path("created").size()).isZero();
        assertThat(answer.path("updated").size()).isZero();
        assertThat(lockVersion(uid)).as("never applied").isZero();
        assertThat(document(uid)).isEqualTo(document);
        assertThat(revisions(uid)).as("the journal is untouched").isEqualTo(1);
        assertThat(outboxRows(uid)).isEqualTo(1);
        assertThat(heldRows(uid)).as("nothing is held aside").isZero();
    }

    @Test
    void eachRefusalIsLoggedWithItsCodeFormAndAppVersion() throws Exception {
        String uid = uid("cwe05");
        upload(G3, FIELD_3, first(G3, uid));
        Logger logger = (Logger) LoggerFactory.getLogger(SubmissionUploads.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            upload(G3, FIELD_3, changed(G3, uid, "second"));
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
            .anySatisfy(line -> assertThat(line)
                .contains(uid).contains("form " + FORM_A).contains("app 6.1.2+57").endsWith("refused: E4127")
                .doesNotContain(FIELD_3).doesNotContain("second"));
    }

    @Test
    void aChangedResendWithEditIsApplied() throws Exception {
        String uid = uid("cwe06");
        upload(G3, DELETER, item(G3, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T5_V1,
            ordinary(G3, uid, "first", "r1", "s1", 1)));

        JsonNode answer = upload(G3, DELETER, item(G3, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T5_V1,
            ordinary(G3, uid, "second", "r1", "s1", 1)));

        assertThat(answer.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(answer.path("failed").size()).isZero();
        assertThat(lockVersion(uid)).isEqualTo(1);
        assertThat(revisions(uid)).isEqualTo(2);
        assertThat(name(uid)).isEqualTo("second");
    }

    @Test
    void anAdministratorsChangeIsApplied() throws Exception {
        String uid = uid("cwe07");
        upload(G3, FIELD_3, first(G3, uid));

        JsonNode answer = upload(G3, ADMIN, changed(G3, uid, "by admin"));

        assertThat(answer.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(answer.path("failed").size()).isZero();
        assertThat(lockVersion(uid)).isEqualTo(1);
        assertThat(name(uid)).isEqualTo("by admin");
    }

    /** Another user's record still needs edit "from users" (E4126), as today, whatever its copy holds. */
    @Test
    void anotherUsersRecordKeepsTodaysRule() throws Exception {
        String uid = uid("cwe08");
        upload(G3, FIELD_1, item(G3, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T1_V1,
            ordinary(G3, uid, "first", "r1", "s1", 1)));

        JsonNode answer = upload(G3, FIELD_2, item(G3, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T1_V1,
            ordinary(G3, uid, "by teammate", "r1", "s1", 1)));

        assertThat(answer.path("failed").path(uid).asText()).startsWith("E4126: ");
        assertThat(lockVersion(uid)).isZero();
    }

    @Test
    void theLegacyRouteBehavesTheSame() throws Exception {
        String uid = uid("cwe09");
        JsonNode created = upload(G1, FIELD_3, first(G1, uid));
        assertThat(created.path("created")).extracting(JsonNode::asText).containsExactly(uid);
        String document = document(uid);

        JsonNode identical = upload(G1, FIELD_3, first(G1, uid));
        assertThat(identical.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(identical.path("failed").size()).isZero();
        assertThat(lockVersion(uid)).isZero();

        JsonNode answer = upload(G1, FIELD_3, changed(G1, uid, "second"));

        assertThat(answer.path("failed").path(uid).asText()).isEqualTo(REFUSAL);
        assertThat(answer.path("updated").size()).isZero();
        assertThat(lockVersion(uid)).isZero();
        assertThat(document(uid)).isEqualTo(document);
        assertThat(revisions(uid)).isEqualTo(1);
        assertThat(heldRows(uid)).isZero();
    }

    @Test
    void aMixedBatchAnswersEachItemByItsOwnRule() throws Exception {
        String fresh = uid("cwe10");
        String same = uid("cwe11");
        String edited = uid("cwe12");
        upload(G3, FIELD_3, first(G3, same), first(G3, edited));

        JsonNode answer = upload(G3, FIELD_3, first(G3, fresh), first(G3, same), changed(G3, edited, "second"));

        assertThat(answer.path("created")).extracting(JsonNode::asText).containsExactly(fresh);
        assertThat(answer.path("updated")).extracting(JsonNode::asText).containsExactly(same);
        assertThat(answer.path("failed").size()).isEqualTo(1);
        assertThat(answer.path("failed").path(edited).asText()).isEqualTo(REFUSAL);
        assertThat(lockVersion(fresh)).isZero();
        assertThat(lockVersion(same)).isZero();
        assertThat(lockVersion(edited)).isZero();
        assertThat(name(edited)).isEqualTo("first");
    }

    @Test
    void theSameChangedCopySentTwiceIsRefusedBothTimes() throws Exception {
        String uid = uid("cwe13");
        upload(G3, FIELD_3, first(G3, uid));

        JsonNode once = upload(G3, FIELD_3, changed(G3, uid, "second"));
        JsonNode twice = upload(G3, FIELD_3, changed(G3, uid, "second"));

        assertThat(once.path("failed").path(uid).asText()).isEqualTo(REFUSAL);
        assertThat(twice.path("failed").path(uid).asText()).isEqualTo(REFUSAL);
        assertThat(twice.path("updated").size()).isZero();
        assertThat(lockVersion(uid)).isZero();
        assertThat(revisions(uid)).isEqualTo(1);
        assertThat(heldRows(uid)).isZero();
    }

    /** A practice upload runs the live checks: the same change is refused there too, and no practice copy is kept. */
    @Test
    void thePracticeRouteRefusesTheSameChange() throws Exception {
        String uid = uid("cwe14");
        upload(G3, FIELD_3, first(G3, uid));

        MockHttpServletRequestBuilder practice = post(BULK_PRACTICE)
            .contentType(MediaType.APPLICATION_JSON)
            .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, FIELD_3))
            .content(json.writeValueAsString(A2Payloads.body(changed(G3, uid, "second"))));
        G3.headers().forEach(practice::header);
        JsonNode answer = ok(practice);

        assertThat(answer.path("failed").path(uid).asText()).isEqualTo(REFUSAL);
        assertThat(lockVersion(uid)).isZero();
        assertThat(heldRows(uid)).isZero();
    }

    /**
     * Golden S5's campaign sequence, with an add-only creator: held before go-live, released by an admin, then the
     * creator sends a changed copy. It is refused; the released row keeps its decision, rule and times, untouched.
     */
    @Test
    void aChangedCopyAfterAGoLiveReleaseIsRefusedAndTheReleasedRowStaysIntact() throws Exception {
        String uid = uid("cwe15");
        goLiveRules.put(A2Seed.ACTIVITY, null, null, Instant.parse(FUTURE), null, "a2-test");
        JsonNode sent = upload(G3, FIELD_3, first(G3, uid));
        assertThat(sent.path("created")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(heldRow(uid)).containsEntry("state", "HELD").containsEntry("reason", "BEFORE_GO_LIVE");

        JsonNode release = ok(post(HELD_ROUTE + "/release").contentType(MediaType.APPLICATION_JSON)
            .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, ADMIN))
            .content("{\"uids\": [\"" + uid + "\"]}"));
        assertThat(release.path("released")).extracting(JsonNode::asText).containsExactly(uid);
        Map<String, Object> released = heldRow(uid);
        assertThat(released).containsEntry("state", "RELEASED").containsEntry("reason", "BEFORE_GO_LIVE");
        assertThat(released.get("decided_by")).isEqualTo(ADMIN);
        assertThat(released.get("go_live_rule_uid")).isNotNull();
        assertThat(released.get("live_from")).isNotNull();
        String document = document(uid);

        JsonNode answer = upload(G3, FIELD_3, changed(G3, uid, "second"));

        assertThat(answer.path("failed").path(uid).asText()).isEqualTo(REFUSAL);
        assertThat(heldRow(uid)).as("the released row, every column").isEqualTo(released);
        assertThat(lockVersion(uid)).isZero();
        assertThat(document(uid)).isEqualTo(document);
        assertThat(revisions(uid)).isEqualTo(1);
    }

    // ------------------------------------------- the goldens' re-sends, by a creator without edit
    // Team one, whose users make the A2 goldens' re-sends, holds edit on FORM_A, so the goldens show what an applied
    // change does. These are the same sequences by field3, who may only add.

    /** W1-17, W3-11: after a server-side correction, the phone's older copy is a change: refused, correction kept. */
    @Test
    void aStaleCopyAfterAServerCorrectionIsRefusedAndTheCorrectionKept() throws Exception {
        String uid = uid("cwe16");
        upload(G3, FIELD_3, first(G3, uid));
        upload(G3, ADMIN, changed(G3, uid, "corrected on the server"));

        JsonNode answer = upload(G3, FIELD_3, first(G3, uid));

        assertThat(answer.path("failed").path(uid).asText()).isEqualTo(REFUSAL);
        assertThat(name(uid)).isEqualTo("corrected on the server");
        assertThat(lockVersion(uid)).isEqualTo(1);
        assertThat(revisions(uid)).isEqualTo(2);
    }

    /**
     * W1-16's last step, J-08: the deleted flag of a copy that does not delete is not the person's change (the save
     * never undeletes), so the same copy sent onto a record an admin deleted changes no content. It is answered as
     * 6.5.11 answered it, {@code updated}, and nothing is written: still deleted.
     */
    @Test
    void aResendOntoADeletedRecordIsAnsweredUpdatedAndWritesNothing() throws Exception {
        String uid = uid("cwe17");
        upload(G3, FIELD_3, first(G3, uid));
        deleteAsAdmin(uid);
        String document = document(uid);

        JsonNode answer = upload(G3, FIELD_3, first(G3, uid));

        assertThat(answer.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(answer.path("failed").size()).isZero();
        assertThat(deleted(uid)).isTrue();
        assertThat(document(uid)).isEqualTo(document);
        assertThat(lockVersion(uid)).as("the delete's version").isEqualTo(1);
        assertThat(revisions(uid)).isEqualTo(2);
        assertThat(outboxRows(uid)).isEqualTo(2);
    }

    /** W1-16, W3-12: a copy whose values changed, onto a deleted record, changes its content: refused. */
    @Test
    void aChangedCopyOntoADeletedRecordIsRefused() throws Exception {
        String uid = uid("cwe22");
        upload(G3, FIELD_3, first(G3, uid));
        deleteAsAdmin(uid);

        JsonNode answer = upload(G3, FIELD_3, changed(G3, uid, "second"));

        assertThat(answer.path("failed").path(uid).asText()).isEqualTo(REFUSAL);
        assertThat(deleted(uid)).isTrue();
        assertThat(name(uid)).isEqualTo("first");
        assertThat(lockVersion(uid)).isEqualTo(1);
        assertThat(revisions(uid)).isEqualTo(2);
    }

    /**
     * W1-08 by a creator without edit: the same data sent onto another assignment of the creator's own team, where they
     * may add, would move the record: refused on both routes, and the record stays where it was. The second team-three
     * assignment exists for this test only.
     */
    @Test
    void aResendThatMovesTheRecordToAnotherAssignmentIsRefused() throws Exception {
        String versioned = uid("cwe23");
        String legacy = uid("cwe24");
        upload(G3, FIELD_3, first(G3, versioned));
        upload(G1, FIELD_3, first(G1, legacy));
        inTransaction(() -> jdbc.update("""
            INSERT INTO assignment (id, uid, team_id, activity_id, org_unit_id, forms, deleted, created_by)
            VALUES ('a2-asg-move', :uid, 'a2-team-three', 'a2-activity', 'a2-ou-v1', CAST(:forms AS jsonb), false,
                    'a2-seed')""", Map.of("uid", MOVE_TARGET, "forms", "[\"" + FORM_A + "\"]")));
        try {
            JsonNode versionedAnswer = upload(G3, FIELD_3, item(G3, versioned, FORM_A, version("FORM_A.v1"),
                MOVE_TARGET, ordinary(G3, versioned, "first", "r1", "s1", 1)));
            JsonNode legacyAnswer = upload(G1, FIELD_3, item(G1, legacy, FORM_A, version("FORM_A.v1"),
                MOVE_TARGET, ordinary(G1, legacy, "first", "r1", "s1", 1)));

            for (Map.Entry<String, JsonNode> sent : Map.of(versioned, versionedAnswer, legacy, legacyAnswer)
                .entrySet()) {
                String uid = sent.getKey();
                assertThat(sent.getValue().path("failed").path(uid).asText()).as(uid).isEqualTo(REFUSAL);
                assertThat(sent.getValue().path("updated").size()).as(uid).isZero();
                assertThat(jdbc.queryForObject("SELECT assignment_uid FROM data_submission WHERE uid = :uid",
                    Map.of("uid", uid), String.class)).as(uid).isEqualTo(ASSIGN_T3_V3);
                assertThat(lockVersion(uid)).as(uid).isZero();
                assertThat(revisions(uid)).as(uid).isEqualTo(1);
            }
        } finally {
            inTransaction(() -> jdbc.update("DELETE FROM assignment WHERE uid = :uid", Map.of("uid", MOVE_TARGET)));
        }
    }

    /**
     * W1-07: the form version is not compared (an update never writes it): the same data on FORM_A v2 is identical and
     * writes nothing; the same with v2's new field filled is a change, refused.
     */
    @Test
    void onANewerFormVersionTheSameDataWritesNothingAndANewValueIsRefused() throws Exception {
        String uid = uid("cwe18");
        upload(G3, FIELD_3, first(G3, uid));
        String document = document(uid);

        JsonNode same = upload(G3, FIELD_3, item(G3, uid, FORM_A, version("FORM_A.v2"), ASSIGN_T3_V3,
            ordinary(G3, uid, "first", "r1", "s1", 1)));
        ObjectNode extra = ordinary(G3, uid, "first", "r1", "s1", 1);
        ((ObjectNode) extra.get("main")).put("a2_extra", "new field");
        JsonNode changed = upload(G3, FIELD_3, item(G3, uid, FORM_A, version("FORM_A.v2"), ASSIGN_T3_V3, extra));

        assertThat(same.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(changed.path("failed").path(uid).asText()).isEqualTo(REFUSAL);
        assertThat(document(uid)).isEqualTo(document);
        assertThat(lockVersion(uid)).isZero();
        assertThat(jdbc.queryForObject("SELECT template_version_uid FROM data_submission WHERE uid = :uid",
            Map.of("uid", uid), String.class)).isEqualTo(version("FORM_A.v1"));
    }

    /**
     * W1-06, J-09: after the village was renamed, an unchanged re-send carries labels the server fills in, not the
     * person: answered {@code updated}, and nothing is written. The labels are not refreshed (a holder of edit's save
     * refreshes them, in a revision, as the goldens show).
     */
    @Test
    void anUnchangedResendAfterARenameIsAnsweredUpdatedAndTheLabelsStay() throws Exception {
        String uid = uid("cwe19");
        upload(G3, FIELD_3, first(G3, uid));
        String document = document(uid);
        try {
            inTransaction(() -> jdbc.update("UPDATE org_unit SET name = :name WHERE uid = :uid",
                Map.of("name", "a2 village 3 renamed", "uid", VILLAGE_3)));

            JsonNode answer = upload(G3, FIELD_3, first(G3, uid));

            assertAnsweredUpdatedAndNothingWritten(answer, uid, document);
            assertThat(jdbc.queryForObject("SELECT org_unit_name FROM data_submission WHERE uid = :uid",
                Map.of("uid", uid), String.class)).isEqualTo("a2 village 3");
        } finally {
            inTransaction(() -> jdbc.update("UPDATE org_unit SET name = :name WHERE uid = :uid",
                Map.of("name", "a2 village 3", "uid", VILLAGE_3)));
        }
    }

    /**
     * W3-03, on the legacy route: an app 5.x re-send carries its rows without ids, as it did at creation; the ids the
     * server mints are not the person's. Answered {@code updated}, and nothing is written: no ids are minted anew, and
     * the row ids minted at creation stay.
     */
    @Test
    void anAppFiveResendWithoutRowIdsIsAnsweredUpdatedAndTheStoredRowIdsStay() throws Exception {
        String uid = uid("cwe20");
        Item g0 = item(G0, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T3_V3, ordinary(G0, uid, "first", "r1", "s1", 1));
        upload(G0, FIELD_3, g0);
        String document = document(uid);

        JsonNode answer = upload(G0, FIELD_3, g0);

        assertAnsweredUpdatedAndNothingWritten(answer, uid, document);
    }

    /**
     * Golden S5's race with a creator without edit: the re-send is checked while its earlier copy is held (so as a new
     * submission), and its hold comes after the admin released that copy, so it is saved again as an update of the
     * released record. That save is refused: the phone is told, and the released row keeps its decision, untouched.
     */
    @Test
    void goldenS5sRaceWithACreatorWithoutEditIsRefusedAndTheReleasedRowStaysIntact() throws Exception {
        String uid = uid("cwe21");
        goLiveRules.put(A2Seed.ACTIVITY, null, null, Instant.parse(FUTURE), null, "a2-test");
        upload(G3, FIELD_3, first(G3, uid));
        SubmissionActor admin = SubmissionActor.of((CurrentUserDetails) users.loadUserByUsername(ADMIN));
        SubmissionActor field3 = SubmissionActor.of((CurrentUserDetails) users.loadUserByUsername(FIELD_3));
        AtomicReference<Map<String, Object>> released = new AtomicReference<>();
        SubmissionIntake releasedMeanwhile = new SubmissionIntake(goLiveRules, held, submissions, assignmentLock) {
            @Override
            public HoldOutcome hold(String heldUid, JsonNode payload, IntakeDecision decision) {
                commands.releaseHeld(new SubmissionCommand.ReleaseHeld(admin,
                    new HeldDecisionRequest(List.of(uid), null, null, null)));
                released.set(heldRow(uid));
                // Not a Spring bean, so its @Transactional opens nothing: the transaction of its own a hold runs in.
                TransactionTemplate own = new TransactionTemplate(transactionManager);
                own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                return own.execute(status -> realHold(heldUid, payload, decision));
            }

            private HoldOutcome realHold(String heldUid, JsonNode payload, IntakeDecision decision) {
                return super.hold(heldUid, payload, decision);
            }
        };
        SubmissionUploads hookedUploads = new SubmissionUploads(submissionService, uploadMapper, objectMapper,
            assignments, formAccess, templateVersions, references, transactionManager, releasedMeanwhile,
            storedSubmissionGuard, submissionLock, assignmentLock, conflictDetection);
        UserDetails user = users.loadUserByUsername(FIELD_3);
        SecurityContextHolder.getContext().setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
        EntitySaveSummaryVM answer;
        try {
            answer = hookedUploads.save(List.of(objectMapper.treeToValue(changed(G3, uid, "second").node,
                DataSubmissionUploadV1Dto.class)), field3, IntakeMode.LIVE);
        } finally {
            SecurityContextHolder.clearContext();
        }

        assertThat(answer.getFailed()).containsExactly(Map.entry(uid, REFUSAL));
        assertThat(released.get()).containsEntry("state", "RELEASED").containsEntry("reason", "BEFORE_GO_LIVE");
        assertThat(heldRow(uid)).as("the released row, every column").isEqualTo(released.get());
        assertThat(name(uid)).isEqualTo("first");
        assertThat(lockVersion(uid)).isZero();
        assertThat(revisions(uid)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- fixture

    private static Item first(Group group, String uid) {
        return changed(group, uid, "first");
    }

    /** Field3's record on team three's assignment, where field3 may add and not edit. */
    private static Item changed(Group group, String uid, String name) {
        return item(group, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T3_V3, ordinary(group, uid, name, "r1", "s1", 1));
    }

    private JsonNode upload(Group group, String login, Item... items) throws Exception {
        MockHttpServletRequestBuilder request = post(group.route())
            .contentType(MediaType.APPLICATION_JSON)
            .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, login))
            .content(json.writeValueAsString(A2Payloads.body(items)));
        group.headers().forEach(request::header);
        return ok(request);
    }

    private JsonNode ok(MockHttpServletRequestBuilder request) throws Exception {
        MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    /**
     * The item is answered {@code updated} alone, and nothing is written: no revision, no outbox row, the stored
     * document byte for byte as before (no rows rewritten, no ids minted) and the record's version unchanged.
     */
    private void assertAnsweredUpdatedAndNothingWritten(JsonNode answer, String uid, String document) {
        assertThat(answer.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(answer.path("failed").size()).isZero();
        assertThat(lockVersion(uid)).as("no new revision").isZero();
        assertThat(revisions(uid)).isEqualTo(1);
        assertThat(outboxRows(uid)).isEqualTo(1);
        assertThat(document(uid)).isEqualTo(document);
        assertThat(heldRows(uid)).isZero();
    }

    private void deleteAsAdmin(String uid) throws Exception {
        MockHttpServletResponse deleted = mvc.perform(delete("/api/v1/dataSubmission/" + uid)
            .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, ADMIN))).andReturn().getResponse();
        assertThat(deleted.getStatus()).isEqualTo(204);
    }

    private Boolean deleted(String uid) {
        return jdbc.queryForObject("SELECT deleted FROM data_submission WHERE uid = :uid", Map.of("uid", uid),
            Boolean.class);
    }

    private Long lockVersion(String uid) {
        return jdbc.queryForObject("SELECT lock_version FROM data_submission WHERE uid = :uid", Map.of("uid", uid),
            Long.class);
    }

    private String document(String uid) {
        return jdbc.queryForObject("SELECT form_data::text FROM data_submission WHERE uid = :uid", Map.of("uid", uid),
            String.class);
    }

    private String name(String uid) {
        return jdbc.queryForObject("SELECT form_data -> 'main' ->> 'a2_name' FROM data_submission WHERE uid = :uid",
            Map.of("uid", uid), String.class);
    }

    private Integer revisions(String uid) {
        return jdbc.queryForObject("""
            SELECT count(*) FROM journal.submission_revision r JOIN data_submission s ON s.id = r.submission_id
            WHERE s.uid = :uid""", Map.of("uid", uid), Integer.class);
    }

    private Integer outboxRows(String uid) {
        return jdbc.queryForObject("SELECT count(*) FROM outbox WHERE submission_uid = :uid", Map.of("uid", uid),
            Integer.class);
    }

    private Integer heldRows(String uid) {
        return jdbc.queryForObject("SELECT count(*) FROM held_submission WHERE uid = :uid", Map.of("uid", uid),
            Integer.class);
    }

    /** The uid's held row, every column but the payload, which is compared through its text. */
    private Map<String, Object> heldRow(String uid) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT h.*, h.payload::text AS payload_text FROM held_submission h WHERE h.uid = :uid""",
            Map.of("uid", uid));
        assertThat(rows).hasSize(1);
        Map<String, Object> row = new java.util.LinkedHashMap<>(rows.get(0));
        row.remove("payload");
        return row;
    }
}
