package org.nmcpye.datarun.jpa.datasubmission.repository;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.IntegrationTest;
import org.nmcpye.datarun.jpa.datasubmission.DataSubmission;
import org.nmcpye.datarun.jpa.datasubmission.repository.CurrentSubmissionReader.CurrentSubmission;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionTestPurge;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What the old readers read of a submission through the journal ({@link CurrentSubmissionReader}) is what they read
 * from its entity while the row is written with each revision: every value the old ETL reads, the document's nodes
 * included, number types and all, on submissions written as the application and the baseline write them. The last
 * modifier's login is the one value not read from the row: it is the login of the user the head credits its change to.
 */
@IntegrationTest
class CurrentSubmissionReaderIT {

    private static final String CREATOR = "current-test";
    private static final String ACTOR = "01CURRENTTESTACTOR00000001";
    private static final String ADMIN = "01CURRENTTESTADMIN00000001";
    private static final String SUBMITTER = "01CURRENTTESTSUBMITTER0001";
    private static final String ACTOR_LOGIN = "current-test-actor";

    /** Documents whose reading could differ: decimals, exponents, big and negative numbers, nulls, text, nesting. */
    private static final List<String> DOCUMENTS = List.of(
        "{\"main\": {\"name\": \"first\", \"count\": 1}, \"rows\": [{\"_id\": \"r1\", \"item\": \"a\"}]}",
        "{\"n\": 2.50, \"m\": 1.0, \"e\": 1e3, \"f\": 0.1, \"neg\": -0.0, \"big\": 12345678901234567890,"
            + " \"long\": 9007199254740993, \"dec\": 12345678901234567890.123, \"tiny\": 1e-7}",
        "{\"main\": {\"none\": null, \"t\": true, \"f\": false, \"empty\": {}, \"list\": [],"
            + " \"arabic\": \"قرية\", \"nested\": [[1, 2.5], {\"x\": [null]}]}}",
        "{}");

    @Autowired
    private CurrentSubmissionReader reader;

    @Autowired
    private DataSubmissionRepository repository;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate tx;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        clean();
        tx.executeWithoutResult(status -> {
            user(ACTOR, "currTest001", ACTOR_LOGIN);
            user(ADMIN, "currTest002", "current-test-admin");
            user(SUBMITTER, "currTest003", "current-test-submitter");
        });
    }

    private void user(String id, String uid, String login) {
        jdbc.update("""
            INSERT INTO app_user (id, uid, login, password_hash, activated, lang_key, created_by)
            VALUES (:id, :uid, :login, 'x', true, 'en', :creator)""",
            Map.of("id", id, "uid", uid, "login", login, "creator", CREATOR));
    }

    @AfterEach
    void tearDown() {
        clean();
    }

    private void clean() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            SubmissionTestPurge.purge(jdbc, "s.created_by = :creator", Map.of("creator", CREATOR));
            jdbc.update("DELETE FROM app_user WHERE id IN (:ids)", Map.of("ids", List.of(ACTOR, ADMIN, SUBMITTER)));
        });
    }

    @Test
    void theCurrentStateIsWhatTheEntityHoldsForEveryKindOfHeadAndDocument() {
        int n = 0;
        for (String document : DOCUMENTS) {
            String created = "cuCreate" + n;
            create(created, document);
            String updated = "cuUpdate" + n;
            create(updated, "{\"before\": 1}");
            update(updated, document, "cuAssign002", "DONE", "other-login");
            String deleted = "cuDelete" + n;
            create(deleted, document);
            delete(deleted);
            String baseline = "cuBaseln" + n;
            baseline(baseline, document);
            for (String uid : List.of(created, updated, deleted, baseline)) {
                assertSameAsTheEntity(uid);
            }
            n++;
        }
    }

    /** No pinned version, no entry time, no status, a null document: absent values stay absent. */
    @Test
    void absentValuesStayAbsent() {
        String uid = "cuAbsent01";
        row(uid, null);
        tx.executeWithoutResult(status -> jdbc.update("""
            UPDATE data_submission SET template_version_uid = NULL, start_entry_time = NULL, form_data = NULL
            WHERE uid = :uid""", Map.of("uid", uid)));
        revision(uid, "CREATE");

        CurrentSubmission current = assertSameAsTheEntity(uid);

        assertThat(current.formVersion()).isNull();
        assertThat(current.formData()).isNull();
        assertThat(current.status()).isNull();
    }

    /**
     * The last modifier's login is the login, read by id from the accounts when it is read, of the user the head
     * credits its change to, whatever the row's own column says: the uploader of a plain upload; the uploader, not the
     * admin, of a held release, which records the admin as actor and the uploader as on-behalf-of; none for a baseline,
     * which names no user, and never the creator in its place, though its row names a modifier other than the creator.
     */
    @Test
    void theLastModifierIsTheUserTheHeadCreditsItsChangeTo() {
        create("cuUploaded", "{}");
        row("cuReleased", "{}");
        tx.executeWithoutResult(s -> append("cuReleased", "CREATE", "HELD_RELEASE", ADMIN, SUBMITTER));
        create("cuChanged0", "{}");
        tx.executeWithoutResult(s -> {
            jdbc.update("UPDATE data_submission SET lock_version = 1 WHERE uid = 'cuChanged0'", Map.of());
            append("cuChanged0", "UPDATE", "UPLOAD", SUBMITTER, null);
        });
        baseline("cuBaseline", "{}");
        tx.executeWithoutResult(s -> jdbc.update(
            "UPDATE data_submission SET last_modified_by = 'someone-else' WHERE uid IN ('cuBaseline', 'cuUploaded')",
            Map.of()));

        assertThat(lastModifiedBy("cuUploaded")).as("the uploader, not the row's column").isEqualTo(ACTOR_LOGIN);
        assertThat(lastModifiedBy("cuReleased")).as("the uploader, not the admin").isEqualTo("current-test-submitter");
        assertThat(lastModifiedBy("cuChanged0")).as("the head's change's user").isEqualTo("current-test-submitter");
        assertThat(lastModifiedBy("cuBaseline")).as("a baseline names no user, and the creator is not one")
            .isNull();

        tx.executeWithoutResult(s -> jdbc.update("UPDATE app_user SET login = 'current-test-renamed' WHERE id = :id",
            Map.of("id", ACTOR)));
        assertThat(lastModifiedBy("cuUploaded")).as("the user's login when it is read")
            .isEqualTo("current-test-renamed");
    }

    private String lastModifiedBy(String uid) {
        return tx.execute(status -> reader.byUid(uid)).orElseThrow().lastModifiedBy();
    }

    @Test
    void aUidNoSubmissionHasReadsNothingAndAStoredSubmissionWithoutARevisionFails() {
        Optional<CurrentSubmission> none = tx.execute(status -> reader.byUid("cuNoSuch001"));
        assertThat(none).isEmpty();

        row("cuNoRevisn", "{}");
        assertThatThrownBy(() -> tx.execute(status -> reader.byUid("cuNoRevisn")))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("without a revision");
    }

    // ---------------------------------------------------------------- the comparison

    private CurrentSubmission assertSameAsTheEntity(String uid) {
        CurrentSubmission current = tx.execute(status -> reader.byUid(uid)).orElseThrow();
        DataSubmission entity = tx.execute(status -> repository.findByUid(uid)).orElseThrow();

        assertThat(current.id()).as(uid).isEqualTo(entity.getId());
        assertThat(current.uid()).as(uid).isEqualTo(entity.getUid());
        assertThat(current.serialNumber()).as(uid).isEqualTo(entity.getSerialNumber());
        assertThat(current.form()).as(uid).isEqualTo(entity.getForm());
        assertThat(current.formVersion()).as(uid).isEqualTo(entity.getFormVersion());
        assertThat(current.assignment()).as(uid).isEqualTo(entity.getAssignment());
        assertThat(current.activity()).as(uid).isEqualTo(entity.getActivity());
        assertThat(current.team()).as(uid).isEqualTo(entity.getTeam());
        assertThat(current.orgUnit()).as(uid).isEqualTo(entity.getOrgUnit());
        assertThat(current.status()).as(uid).isEqualTo(entity.getStatus());
        assertThat(current.deleted()).as(uid).isEqualTo(Boolean.TRUE.equals(entity.getDeleted()));
        assertThat(current.version()).as(uid).isEqualTo(entity.getLockVersion());
        assertThat(current.createdBy()).as(uid).isEqualTo(entity.getCreatedBy());
        assertThat(current.createdDate()).as(uid).isEqualTo(entity.getCreatedDate());
        assertThat(current.startEntryTime()).as(uid).isEqualTo(entity.getStartEntryTime());
        assertThat(current.formData()).as(uid).isEqualTo(entity.getFormData());
        assertSameNodes(uid, current.formData(), entity.getFormData());
        return current;
    }

    /** Equal trees whose nodes are also of the same classes: a decimal read as a double on both sides. */
    private static void assertSameNodes(String where, JsonNode current, JsonNode entity) {
        if (current == null || entity == null) {
            assertThat(current).as(where).isEqualTo(entity);
            return;
        }
        assertThat(current.getClass()).as(where).isEqualTo(entity.getClass());
        if (current.isObject()) {
            assertThat(current.properties().stream().map(Map.Entry::getKey).toList()).as(where)
                .isEqualTo(entity.properties().stream().map(Map.Entry::getKey).toList());
            current.properties().forEach(field ->
                assertSameNodes(where + "." + field.getKey(), field.getValue(), entity.get(field.getKey())));
        } else if (current.isArray()) {
            assertThat(current.size()).as(where).isEqualTo(entity.size());
            Iterator<JsonNode> others = entity.elements();
            int i = 0;
            for (JsonNode element : current) {
                assertSameNodes(where + "[" + i++ + "]", element, others.next());
            }
        }
    }

    // ---------------------------------------------------------------- fixture

    private static String id(String uid) {
        return ("01CURRENT" + uid.toUpperCase() + "00000000000000000").substring(0, 26);
    }

    private void row(String uid, String document) {
        tx.executeWithoutResult(status -> jdbc.update("""
                INSERT INTO data_submission (id, uid, template_uid, template_version_uid, template_version_no,
                                             assignment_uid, activity_uid, team_uid, org_unit_uid, status,
                                             form_data, lock_version, created_by, created_date,
                                             last_modified_by, last_modified_date, deleted, start_entry_time)
                VALUES (:id, :uid, 'cuForm00001', 'cuFormVer01', 1, 'cuAssign001', 'cuActivity1', 'cuTeam00001',
                        'cuOrgUnit01', NULL, CAST(:document AS jsonb), 0, :creator,
                        timezone('UTC', now()) - interval '1 second' + interval '123456 microseconds',
                        :creator, timezone('UTC', now()), false, timezone('UTC', now()) - interval '10 minutes')""",
            new MapSqlParameterSource().addValue("id", id(uid)).addValue("uid", uid).addValue("document", document)
                .addValue("creator", CREATOR)));
    }

    private void create(String uid, String document) {
        row(uid, document);
        revision(uid, "CREATE");
    }

    private void revision(String uid, String kind) {
        tx.executeWithoutResult(status -> append(uid, kind));
    }

    private void update(String uid, String document, String assignment, String flowStatus, String modifiedBy) {
        tx.executeWithoutResult(s -> {
            jdbc.update("""
                    UPDATE data_submission SET form_data = CAST(:document AS jsonb), assignment_uid = :assignment,
                                               status = :status, last_modified_by = :modifiedBy,
                                               lock_version = lock_version + 1,
                                               last_modified_date = timezone('UTC', now())
                    WHERE uid = :uid""",
                new MapSqlParameterSource().addValue("uid", uid).addValue("document", document)
                    .addValue("assignment", assignment).addValue("status", flowStatus)
                    .addValue("modifiedBy", modifiedBy));
            append(uid, "UPDATE");
        });
    }

    private void delete(String uid) {
        tx.executeWithoutResult(s -> {
            jdbc.update("""
                UPDATE data_submission SET deleted = true, deleted_at = timezone('UTC', now()),
                                           lock_version = lock_version + 1
                WHERE uid = :uid""", Map.of("uid", uid));
            append(uid, "DELETE");
        });
    }

    /** The revision the persistence layer appends after a change: the row's state, copied by the database. */
    private void append(String uid, String kind) {
        append(uid, kind, "UPLOAD", ACTOR, null);
    }

    private void append(String uid, String kind, String command, String actor, String onBehalfOf) {
        jdbc.update("""
                INSERT INTO journal.submission_revision (submission_id, version, previous_version, kind, command,
                                                         actor_user_id, on_behalf_of_user_id, form_data, metadata)
                SELECT s.id, s.lock_version, CASE WHEN :kind = 'CREATE' THEN NULL ELSE s.lock_version - 1 END, :kind,
                       :command, :actor, :onBehalfOf, s.form_data, journal.submission_revision_metadata(s)
                FROM data_submission s WHERE s.uid = :uid""",
            new MapSqlParameterSource().addValue("uid", uid).addValue("kind", kind).addValue("command", command)
                .addValue("actor", actor).addValue("onBehalfOf", onBehalfOf));
    }

    /** A submission whose journal starts with a baseline of its row, as the journal's first migration wrote it. */
    private void baseline(String uid, String document) {
        row(uid, document);
        tx.executeWithoutResult(s -> jdbc.update("""
            INSERT INTO journal.submission_revision (submission_id, version, kind, command, actor_system, form_data,
                                                     metadata)
            SELECT s.id, s.lock_version, 'BASELINE', 'MIGRATION', 'MIGRATION', s.form_data,
                   journal.submission_revision_metadata(s)
            FROM data_submission s WHERE s.uid = :uid""", Map.of("uid", uid)));
    }
}
