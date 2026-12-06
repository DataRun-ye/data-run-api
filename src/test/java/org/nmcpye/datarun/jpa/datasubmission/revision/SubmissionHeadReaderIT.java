package org.nmcpye.datarun.jpa.datasubmission.revision;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.IntegrationTest;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionHeadReader.Head;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The journal's read of current state ({@link SubmissionHeadReader}) on submissions written as the application and
 * the baseline write them: each change writes the row, then its revision from the row in the same transaction. A
 * submission's head is its newest revision, read by id and in batches, with the state that revision recorded.
 */
@IntegrationTest
class SubmissionHeadReaderIT {

    private static final String CREATOR = "head-test";
    private static final String ACTOR = "01HEADTESTACTOR00000000001";
    private static final String ADMIN = "01HEADTESTADMIN00000000001";
    private static final String SUBMITTER = "01HEADTESTSUBMITTER0000001";
    private static final String ID_PREFIX = "01HEADTEST";

    @Autowired
    private SubmissionHeadReader heads;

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
            user(ACTOR, "headTest001", "head-test-actor");
            user(ADMIN, "headTest002", "head-test-admin");
            user(SUBMITTER, "headTest003", "head-test-submitter");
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
    void theHeadIsTheNewestRevisionWithTheStateItRecorded() {
        String id = create("hdNewest001", "{\"name\": \"first\", \"count\": 1}", "hdAssign001");
        update(id, "{\"name\": \"second\", \"count\": 2.50}", "hdAssign002", "DONE");

        Head head = read(() -> heads.head(id)).orElseThrow();

        assertThat(head.submissionId()).isEqualTo(id);
        assertThat(head.version()).isEqualTo(1);
        assertThat(head.deleted()).isFalse();
        assertThat(head.document()).as("form_data as the database prints it").isEqualTo(
            jdbc.queryForObject("SELECT form_data::text FROM journal.submission_revision WHERE submission_id = :id "
                + "AND version = 1", Map.of("id", id), String.class)).contains("2.50").doesNotContain("first");
        assertThat(head.metadata().path("assignment_uid").asText()).isEqualTo("hdAssign002");
        assertThat(head.metadata().path("status").asText()).isEqualTo("DONE");
        assertThat(head.changedAt()).as("an application revision's state was reached when it was recorded")
            .isEqualTo(recordedAt(id, 1));
    }

    /**
     * The head holds the row's version, document and state for every submission written so: what integrity check 11
     * compares, and found equal for 68,907 of 68,907 submissions on staging (2026-12-06).
     */
    @Test
    void everyHeadHoldsItsRowsVersionDocumentAndState() {
        String created = create("hdRowState1", "{\"n\": 1}", "hdAssign001");
        String updated = create("hdRowState2", "{\"n\": 1}", "hdAssign001");
        update(updated, "{\"n\": 12345678901234567890.123}", "hdAssign002", null);
        String deleted = create("hdRowState3", "{\"n\": 1}", "hdAssign001");
        delete(deleted);

        for (String id : List.of(created, updated, deleted)) {
            Head head = read(() -> heads.head(id)).orElseThrow();
            Map<String, Object> row = jdbc.queryForMap("""
                SELECT lock_version, form_data::text AS document, deleted,
                       journal.submission_revision_metadata(s)::text AS metadata
                FROM data_submission s WHERE id = :id""", Map.of("id", id));
            assertThat(head.version()).as(id).isEqualTo(row.get("lock_version"));
            assertThat(head.document()).as(id).isEqualTo(row.get("document"));
            assertThat(head.deleted()).as(id).isEqualTo(row.get("deleted"));
            assertThat(jdbc.queryForObject("SELECT CAST(:head AS jsonb) = CAST(:row AS jsonb)",
                new MapSqlParameterSource().addValue("head", head.metadata().toString())
                    .addValue("row", row.get("metadata")), Boolean.class)).as(id).isTrue();
        }
    }

    /**
     * A baseline recorded a state reached before the journal started: its state was reached when the row last changed,
     * as the baseline recorded it, else, when it recorded no such time, when the baseline was recorded.
     */
    @Test
    void aBaselineHeadsStateWasReachedWhenItsRowLastChanged() {
        String dated = baseline("hdBaseline1", "2026-01-02 03:04:05.123456");
        String undated = baseline("hdBaseline2", null);

        assertThat(read(() -> heads.head(dated)).orElseThrow().changedAt())
            .isEqualTo(OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 123_456_000, ZoneOffset.UTC));
        assertThat(read(() -> heads.head(undated)).orElseThrow().changedAt()).isEqualTo(recordedAt(undated, 0));
    }

    @Test
    void aDeletedSubmissionIsDeletedAtItsHead() {
        String id = create("hdDeleted01", "{\"n\": 1}", "hdAssign001");
        delete(id);

        Head head = read(() -> heads.head(id)).orElseThrow();

        assertThat(head.version()).isEqualTo(1);
        assertThat(head.deleted()).isTrue();
        assertThat(head.document()).as("a delete keeps the values").contains("\"n\": 1");
    }

    /**
     * The head names who made its change by id: its actor, and the uploader an admin acted for in a held release
     * (which records the admin as actor); a baseline, recorded by a system command, names no user.
     */
    @Test
    void theHeadNamesWhoMadeItsChangeById() {
        String uploaded = create("hdWhoUpld01", "{\"n\": 1}", "hdAssign001");
        String released = row("hdWhoRels01", "{\"n\": 1}", "hdAssign001");
        tx.executeWithoutResult(s -> jdbc.update("""
            INSERT INTO journal.submission_revision (submission_id, version, kind, command, actor_user_id,
                                                     on_behalf_of_user_id, reason, form_data, metadata)
            SELECT s.id, s.lock_version, 'CREATE', 'HELD_RELEASE', :admin, :submitter, 'released', s.form_data,
                   journal.submission_revision_metadata(s)
            FROM data_submission s WHERE s.id = :id""",
            Map.of("id", released, "admin", ADMIN, "submitter", SUBMITTER)));
        update(released, "{\"n\": 2}", "hdAssign001", null);
        String releasedOnly = row("hdWhoRels02", "{\"n\": 1}", "hdAssign001");
        tx.executeWithoutResult(s -> jdbc.update("""
            INSERT INTO journal.submission_revision (submission_id, version, kind, command, actor_user_id,
                                                     on_behalf_of_user_id, form_data, metadata)
            SELECT s.id, s.lock_version, 'CREATE', 'HELD_RELEASE', :admin, :submitter, s.form_data,
                   journal.submission_revision_metadata(s)
            FROM data_submission s WHERE s.id = :id""",
            Map.of("id", releasedOnly, "admin", ADMIN, "submitter", SUBMITTER)));
        String baseline = baseline("hdWhoBase01", null);

        Map<String, Head> read = read(() -> heads.heads(List.of(uploaded, released, releasedOnly, baseline))).stream()
            .collect(Collectors.toMap(Head::submissionId, head -> head));

        assertThat(read.get(uploaded)).extracting(Head::actorUserId, Head::onBehalfOfUserId)
            .containsExactly(ACTOR, null);
        assertThat(read.get(releasedOnly)).as("a release: the admin acted for the uploader")
            .extracting(Head::actorUserId, Head::onBehalfOfUserId).containsExactly(ADMIN, SUBMITTER);
        assertThat(read.get(released)).as("the head's own change, not an older revision's")
            .extracting(Head::actorUserId, Head::onBehalfOfUserId).containsExactly(ACTOR, null);
        assertThat(read.get(baseline)).extracting(Head::actorUserId, Head::onBehalfOfUserId)
            .containsExactly(null, null);
    }

    @Test
    void headsAreReadInBatchesOneEachAndASubmissionWithoutARevisionHasNone() {
        String first = create("hdBatch0001", "{\"n\": 1}", "hdAssign001");
        String second = create("hdBatch0002", "{\"n\": 1}", "hdAssign001");
        update(second, "{\"n\": 2}", "hdAssign001", null);
        String withoutRevision = row("hdBatch0003", "{\"n\": 1}", "hdAssign001");

        List<Head> read = read(() -> heads.heads(List.of(first, second, second, withoutRevision, ID_PREFIX + "NONE")));

        assertThat(read).extracting(Head::submissionId).containsExactlyInAnyOrder(first, second);
        assertThat(read).filteredOn(head -> head.submissionId().equals(second)).singleElement()
            .satisfies(head -> assertThat(head.version()).isEqualTo(1));
        assertThat(read(() -> heads.head(withoutRevision))).isEmpty();
        assertThat(read(() -> heads.heads(List.of()))).isEmpty();
    }

    @Test
    void theVersionsAreTheHeadsVersions() {
        String first = create("hdVersion01", "{\"n\": 1}", "hdAssign001");
        String second = create("hdVersion02", "{\"n\": 1}", "hdAssign001");
        update(second, "{\"n\": 2}", "hdAssign001", null);
        delete(second);
        String withoutRevision = row("hdVersion03", "{\"n\": 1}", "hdAssign001");

        assertThat(read(() -> heads.versions(List.of(first, second, withoutRevision))))
            .containsExactlyInAnyOrderEntriesOf(Map.of(first, 0L, second, 2L));
        assertThat(read(() -> heads.versions(List.of()))).isEmpty();
    }

    // ---------------------------------------------------------------- fixture

    private <T> T read(Supplier<T> reading) {
        return tx.execute(status -> reading.get());
    }

    private static String id(String uid) {
        return (ID_PREFIX + uid.toUpperCase() + "0000000000000000").substring(0, 26);
    }

    /** A row without a revision, which only SQL outside the application can leave. */
    private String row(String uid, String document, String assignment) {
        String id = id(uid);
        tx.executeWithoutResult(status -> jdbc.update("""
                INSERT INTO data_submission (id, uid, template_uid, template_version_uid, template_version_no,
                                             assignment_uid, activity_uid, team_uid, org_unit_uid, status,
                                             form_data, lock_version, created_by, created_date,
                                             last_modified_by, last_modified_date, deleted)
                VALUES (:id, :uid, 'hdForm00001', 'hdFormVer01', 1, :assignment, 'hdActivity1', 'hdTeam00001',
                        'hdOrgUnit01', NULL, CAST(:document AS jsonb), 0, :creator, timezone('UTC', now()),
                        :creator, timezone('UTC', now()), false)""",
            new MapSqlParameterSource().addValue("id", id).addValue("uid", uid).addValue("assignment", assignment)
                .addValue("document", document).addValue("creator", CREATOR)));
        return id;
    }

    private String create(String uid, String document, String assignment) {
        String id = row(uid, document, assignment);
        revision(id, "CREATE");
        return id;
    }

    private void update(String id, String document, String assignment, String status) {
        tx.executeWithoutResult(s -> {
            jdbc.update("""
                    UPDATE data_submission SET form_data = CAST(:document AS jsonb), assignment_uid = :assignment,
                                               status = :status, lock_version = lock_version + 1,
                                               last_modified_date = timezone('UTC', now())
                    WHERE id = :id""",
                new MapSqlParameterSource().addValue("id", id).addValue("document", document)
                    .addValue("assignment", assignment).addValue("status", status));
            append(id, "UPDATE");
        });
    }

    private void delete(String id) {
        tx.executeWithoutResult(s -> {
            jdbc.update("""
                UPDATE data_submission SET deleted = true, deleted_at = timezone('UTC', now()),
                                           lock_version = lock_version + 1
                WHERE id = :id""", Map.of("id", id));
            append(id, "DELETE");
        });
    }

    private void revision(String id, String kind) {
        tx.executeWithoutResult(s -> append(id, kind));
    }

    /** The revision the persistence layer appends after a change: the row's state, copied by the database. */
    private void append(String id, String kind) {
        jdbc.update("""
                INSERT INTO journal.submission_revision (submission_id, version, previous_version, kind, command,
                                                         actor_user_id, form_data, metadata)
                SELECT s.id, s.lock_version, CASE WHEN :kind = 'CREATE' THEN NULL ELSE s.lock_version - 1 END, :kind,
                       'UPLOAD', :actor, s.form_data, journal.submission_revision_metadata(s)
                FROM data_submission s WHERE s.id = :id""",
            new MapSqlParameterSource().addValue("id", id).addValue("kind", kind).addValue("actor", ACTOR));
    }

    /** A submission whose journal starts with a baseline of its row, as the journal's first migration wrote it. */
    private String baseline(String uid, String lastModified) {
        String id = row(uid, "{\"n\": 1}", "hdAssign001");
        tx.executeWithoutResult(s -> {
            jdbc.update("UPDATE data_submission SET last_modified_date = CAST(:at AS timestamp) WHERE id = :id",
                new MapSqlParameterSource().addValue("id", id).addValue("at", lastModified));
            jdbc.update("""
                INSERT INTO journal.submission_revision (submission_id, version, kind, command, actor_system,
                                                         form_data, metadata)
                SELECT s.id, s.lock_version, 'BASELINE', 'MIGRATION', 'MIGRATION', s.form_data,
                       journal.submission_revision_metadata(s)
                FROM data_submission s WHERE s.id = :id""", Map.of("id", id));
        });
        return id;
    }

    private OffsetDateTime recordedAt(String id, long version) {
        return jdbc.queryForObject("""
                SELECT recorded_at FROM journal.submission_revision WHERE submission_id = :id AND version = :version""",
            new MapSqlParameterSource().addValue("id", id).addValue("version", version), OffsetDateTime.class);
    }
}
