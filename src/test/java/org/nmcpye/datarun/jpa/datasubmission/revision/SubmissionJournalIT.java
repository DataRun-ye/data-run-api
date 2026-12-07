package org.nmcpye.datarun.jpa.datasubmission.revision;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.IntegrationTest;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Attribution;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Command;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Document;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Entered;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Kind;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.ProgressStatus;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Revision;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.State;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Subject;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Submission;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The journal's API reads both shapes, item by item, and accepted revisions only: a schema-0 item's stored uids come
 * back as the ids of the rows they name, its kind derived from consecutive states, its entered times by their one
 * meaning; a schema-1 item, as R1 appends it, reads from its payload and detail; an item of another type, as the
 * lifecycle move will append it, is invisible to every read.
 */
@IntegrationTest
class SubmissionJournalIT {

    private static final OffsetDateTime ROW_START = OffsetDateTime.of(2026, 11, 20, 5, 0, 0, 250_000_000, ZoneOffset.UTC);
    private static final OffsetDateTime ROW_END = OffsetDateTime.of(2026, 11, 20, 5, 10, 0, 0, ZoneOffset.UTC);
    private static final Entered ROW_TIMES = new Entered(ROW_START, ROW_END);
    private static final String DOCUMENT = "{\"main\": {\"n\": 2.50, \"big\": 12345678901234567890, \"t\": \"قرية\"}}";

    @Autowired
    private SubmissionJournal journal;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private JournalFixture fixture;
    private TransactionTemplate tx;

    @BeforeEach
    void seed() {
        tx = new TransactionTemplate(transactionManager);
        fixture = new JournalFixture(jdbc, transactionManager, "JRN");
        fixture.purge();
        fixture.seed("uploader", "admin", "other");
    }

    @AfterEach
    void purge() {
        fixture.purge();
    }

    @Test
    void aSchemaZeroHeadReadsAsIdsWithItsIdentity() {
        String id = fixture.row("created", DOCUMENT);
        fixture.change(id, "created_by_user_id = :u", Map.of("u", fixture.id("uploader")), false);
        fixture.legacyItem(id, "CREATE", "UPLOAD", "uploader", null, null);

        Submission submission = read(id);

        assertThat(submission.id()).isEqualTo(id);
        assertThat(submission.identity().serialNumber()).isEqualTo(stored(id, "serial_number", Long.class));
        assertThat(submission.identity().formId()).isEqualTo(fixture.formId);
        assertThat(submission.identity().created())
            .isEqualTo(OffsetDateTime.of(2026, 11, 21, 8, 0, 0, 123_456_000, ZoneOffset.UTC));
        assertThat(submission.identity().creatorId()).isEqualTo(fixture.id("uploader"));
        assertThat(submission.head().version()).isZero();
        assertThat(submission.head().command()).isEqualTo(Command.UPLOAD);
        assertThat(submission.head().attribution()).isEqualTo(new Attribution(fixture.id("uploader"), null, null));
        assertThat(submission.head().changedAt()).isEqualTo(recordedAt(id, 0));
        assertThat(submission.head().state()).isEqualTo(new State(fixture.formVersionId,
            new Subject(Subject.Type.ORG_UNIT, fixture.orgUnitId), fixture.activityId, fixture.assignmentId,
            ProgressStatus.DONE, false, ROW_TIMES,
            new Document(Document.Format.PHONE, stored(id, "form_data::text", String.class))));
        assertThat(submission.head().state().document().text()).as("the database's own text: every number exact")
            .contains("2.50", "12345678901234567890");
    }

    /** A uid that names no row gives no id; the item still reads, as today's readers read it. */
    @Test
    void aStoredUidThatNamesNothingGivesNoId() {
        String id = fixture.row("unknown", "{}");
        fixture.change(id, """
            template_uid = 'jrnNoForm01', template_version_uid = 'jrnNoVers01', assignment_uid = 'jrnNoAssig1',
            activity_uid = 'jrnNoActiv1', org_unit_uid = 'jrnNoOrgUn1', status = NULL, form_data = NULL""",
            Map.of(), false);
        fixture.legacyItem(id, "CREATE", "LEGACY_UPLOAD", "uploader", null, null);

        Submission submission = read(id);

        assertThat(submission.identity().formId()).isNull();
        assertThat(submission.head().state()).isEqualTo(
            new State(null, null, null, null, null, false, ROW_TIMES, null));
    }

    @Test
    void theKindIsDerivedFromConsecutiveAcceptedStatesAndEqualsTheStoredOne() {
        String id = fixture.row("kinds", "{\"v\": 0}");
        fixture.legacyItem(id, "CREATE", "UPLOAD", "uploader", null, null);
        fixture.change(id, "form_data = '{\"v\": 1}'::jsonb", Map.of(), true);
        fixture.legacyItem(id, "UPDATE", "UPLOAD", "uploader", null, null);
        fixture.change(id, "deleted = true, deleted_at = TIMESTAMP '2026-11-23 10:00:00'", Map.of(), true);
        fixture.legacyItem(id, "DELETE", "ADMIN_DELETE", "admin", null, null);
        fixture.change(id, "form_data = '{\"v\": 3}'::jsonb", Map.of(), true);
        fixture.legacyItem(id, "UPDATE", "UPLOAD", "uploader", null, null);
        fixture.change(id, "form_data = '{\"v\": 9}'::jsonb", Map.of(), true);
        fixture.change(id, "form_data = '{\"v\": 10}'::jsonb", Map.of(), true);
        fixture.baseline(id, "GAP_REPAIR");
        fixture.change(id, "deleted = false", Map.of(), true);
        fixture.legacyItem(id, "UPDATE", "UPLOAD", "other", null, null);

        List<Revision> revisions = revisions(id);

        assertThat(revisions).extracting(Revision::version, Revision::command, Revision::kind).containsExactly(
            tuple(0L, Command.UPLOAD, Kind.CREATE),
            tuple(1L, Command.UPLOAD, Kind.UPDATE),
            tuple(2L, Command.ADMIN_DELETE, Kind.DELETE),
            tuple(3L, Command.UPLOAD, Kind.UPDATE),
            tuple(5L, Command.GAP_REPAIR, Kind.BASELINE),
            tuple(6L, Command.UPLOAD, Kind.RESTORE));
        assertThat(storedKinds(id)).as("every kind the write path stored is the derived one; a restore it stores "
                + "as UPDATE, which its check allows")
            .containsExactly("CREATE", "UPDATE", "DELETE", "UPDATE", "BASELINE", "UPDATE");
        assertThat(revisions.get(2).attribution()).isEqualTo(new Attribution(fixture.id("admin"), null, null));
        assertThat(revisions.get(4).attribution()).as("a system command names no user")
            .isEqualTo(new Attribution(null, null, null));
        assertThat(revision(id, 2))
            .hasValueSatisfying(revision -> assertThat(revision).isEqualTo(revisions.get(2)));
        assertThat(revision(id, 4)).as("no revision at a gap's skipped version")
            .isEmpty();
    }

    /**
     * Entered has one meaning, the times the upload that made the item carried. A schema-0 item recorded none, and the
     * row's are the creating upload's; a server-side change carries the previous state's. The head reads them as the
     * history does.
     */
    @Test
    void enteredIsTheTimesOfTheUploadThatMadeTheItem() {
        String created = fixture.row("enteredA", "{}");
        fixture.legacyItem(created, "CREATE", "UPLOAD", "uploader", null, null);
        fixture.change(created, "deleted = true", Map.of(), true);
        fixture.legacyItem(created, "DELETE", "ADMIN_DELETE", "admin", null, null);

        String updated = fixture.row("enteredB", "{}");
        fixture.legacyItem(updated, "CREATE", "UPLOAD", "uploader", null, null);
        fixture.change(updated, "form_data = '{\"v\": 1}'::jsonb", Map.of(), true);
        fixture.legacyItem(updated, "UPDATE", "UPLOAD", "uploader", null, null);
        fixture.change(updated, "deleted = true", Map.of(), true);
        fixture.legacyItem(updated, "DELETE", "ADMIN_DELETE", "admin", null, null);

        String released = fixture.row("enteredC", "{}");
        fixture.legacyItem(released, "CREATE", "HELD_RELEASE", "admin", "uploader", "a note");

        String unchanged = fixture.row("enteredD", "{}");
        fixture.baseline(unchanged, "MIGRATION");

        String changedBefore = fixture.row("enteredE", "{}");
        fixture.change(changedBefore, "form_data = '{\"v\": 1}'::jsonb", Map.of(), true);
        fixture.baseline(changedBefore, "MIGRATION");
        fixture.change(changedBefore, "form_data = '{\"v\": 2}'::jsonb", Map.of(), true);
        fixture.change(changedBefore, "form_data = '{\"v\": 3}'::jsonb", Map.of(), true);
        fixture.baseline(changedBefore, "GAP_REPAIR");

        assertThat(entered(created)).containsExactly(ROW_TIMES, ROW_TIMES);
        assertThat(entered(updated)).containsExactly(ROW_TIMES, Entered.NONE, Entered.NONE);
        assertThat(entered(released)).containsExactly(ROW_TIMES);
        assertThat(entered(unchanged)).as("a baseline at version 0: unchanged since its creation")
            .containsExactly(ROW_TIMES);
        assertThat(entered(changedBefore)).containsExactly(Entered.NONE, Entered.NONE);
        for (String id : List.of(created, updated, released, unchanged, changedBefore)) {
            List<Entered> history = entered(id);
            assertThat(read(id).head().state().entered()).as("the head reads as its history: " + id)
                .isEqualTo(history.get(history.size() - 1));
        }
        assertThat(read(released).head().attribution())
            .isEqualTo(new Attribution(fixture.id("admin"), fixture.id("uploader"), "a note"));
    }

    @Test
    void aBaselinesChangeIsDatedWhenItsStateWasReached() {
        String id = fixture.row("baseline", "{}");
        fixture.baseline(id, "MIGRATION");

        assertThat(read(id).head().changedAt())
            .isEqualTo(OffsetDateTime.of(2026, 11, 22, 9, 30, 0, 500_000_000, ZoneOffset.UTC));
        assertThat(revisions(id).get(0).recordedAt()).isEqualTo(recordedAt(id, 0));
    }

    /**
     * After a rollback from R1, this release reads the schema-1 items R1 appended, and appends schema-0 ones after
     * them: each reads by its own shape, the kind and entered across both.
     */
    @Test
    void schemaOneItemsReadByTheirPayloadAndDetailBesideSchemaZeroOnes() {
        String id = fixture.row("schemaOne", "{}");
        fixture.legacyItem(id, "CREATE", "UPLOAD", "uploader", null, null);
        fixture.item(id, "REVISION", 1, "UPLOAD", "uploader", """
                {"formVersionId": "%s", "subject": {"type": "ORG_UNIT", "id": "%s"}, "activityId": "%s",
                 "assignmentId": "%s", "progressStatus": "IN_PROGRESS", "deleted": false,
                 "entered": {"start": "2026-12-01T06:00:00Z", "end": "2026-12-01T06:30:00.5Z"},
                 "document": {"main": {"n": 1.10}}}""".formatted(fixture.formVersionId, fixture.otherOrgUnitId,
                fixture.activityId, fixture.otherAssignmentId),
            "{\"reason\": null}");
        fixture.change(id, "deleted = true", Map.of(), true);
        fixture.legacyItem(id, "DELETE", "ADMIN_DELETE", "admin", null, null);

        List<Revision> revisions = revisions(id);

        Entered r1 = new Entered(OffsetDateTime.of(2026, 12, 1, 6, 0, 0, 0, ZoneOffset.UTC),
            OffsetDateTime.of(2026, 12, 1, 6, 30, 0, 500_000_000, ZoneOffset.UTC));
        assertThat(revisions.get(1).state()).isEqualTo(new State(fixture.formVersionId,
            new Subject(Subject.Type.ORG_UNIT, fixture.otherOrgUnitId), fixture.activityId, fixture.otherAssignmentId,
            ProgressStatus.IN_PROGRESS, false, r1, new Document(Document.Format.PHONE, "{\"main\": {\"n\": 1.10}}")));
        assertThat(revisions).extracting(Revision::kind).containsExactly(Kind.CREATE, Kind.UPDATE, Kind.DELETE);
        assertThat(revisions.get(2).state().entered()).as("a server-side change carries the schema-1 state's")
            .isEqualTo(r1);
        assertThat(read(id).head().state().entered()).isEqualTo(r1);
    }

    @Test
    void aBaselineOfSchemaOneIsDatedByItsDetail() {
        String id = fixture.row("baselineOne", "{}");
        fixture.change(id, "lock_version = 4", Map.of(), false);
        tx.executeWithoutResult(status -> jdbc.update("""
            INSERT INTO journal.submission_revision (submission_id, version, item_type, command, actor_system,
                                                     payload_schema, payload, detail)
            VALUES (:id, 4, 'REVISION', 'MIGRATION', 'MIGRATION', 1,
                    '{"deleted": false, "entered": {"start": null, "end": null}, "document": null}'::jsonb,
                    '{"stateReachedAt": "2026-10-01T12:00:00Z"}'::jsonb)""", Map.of("id", id)));

        Submission submission = read(id);

        assertThat(submission.head().changedAt()).isEqualTo(OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.UTC));
        assertThat(submission.head().state().document()).as("a JSON null document is kept as stored")
            .isEqualTo(new Document(Document.Format.PHONE, "null"));
        assertThat(revisions(id)).extracting(Revision::kind)
            .containsExactly(Kind.BASELINE);
    }

    /** The lifecycle move appends holds and kept copies to the stream; this release reads past them. */
    @Test
    void itemsOfAnotherTypeAreInvisibleToEveryRead() {
        String id = fixture.row("held", "{\"v\": 0}");
        fixture.legacyItem(id, "CREATE", "UPLOAD", "uploader", null, null);
        fixture.item(id, "HOLD", 1, "UPLOAD", "other", "{\"input\": {}}", "{}");
        fixture.change(id, "form_data = '{\"v\": 2}'::jsonb", Map.of(), true);
        fixture.legacyItem(id, "UPDATE", "UPLOAD", "uploader", null, null);
        fixture.item(id, "PHONE_COPY", 1, "UPLOAD", "other", "{\"copy\": {}}", "{}");

        String onlyHeld = fixture.row("onlyHeld", "{}");
        fixture.item(onlyHeld, "HOLD", 1, "UPLOAD", "other", "{\"input\": {}}", "{}");

        assertThat(read(id).head().version()).as("the newest accepted revision").isEqualTo(2);
        assertThat(versions(Set.of(id, onlyHeld))).isEqualTo(Map.of(id, 2L));
        assertThat(revisions(id)).extracting(Revision::version, Revision::kind)
            .containsExactly(tuple(0L, Kind.CREATE), tuple(2L, Kind.UPDATE));
        assertThat(revision(id, 1)).isEmpty();
        assertThat(submission(onlyHeld)).as("no accepted revision, not a submission yet")
            .isEmpty();
        assertThat(revisions(onlyHeld)).isEmpty();
    }

    @Test
    void aBatchReadsEachSubmissionAtItsHeadAndLeavesOutWhatItCannot() {
        String first = fixture.row("batchA", "{}");
        fixture.legacyItem(first, "CREATE", "UPLOAD", "uploader", null, null);
        String second = fixture.row("batchB", "{}");
        fixture.legacyItem(second, "CREATE", "UPLOAD", "uploader", null, null);
        fixture.change(second, "form_data = '{\"v\": 1}'::jsonb", Map.of(), true);
        fixture.legacyItem(second, "UPDATE", "UPLOAD", "uploader", null, null);
        String noItem = fixture.row("batchC", "{}");

        assertThat(submissions(List.of(first, second, noItem, "NOSUCHSUBMISSION00000000000")))
            .extracting(Submission::id, submission -> submission.head().version())
            .containsExactlyInAnyOrder(tuple(first, 0L), tuple(second, 1L));
        assertThat(versions(List.of(first, second, noItem)))
            .isEqualTo(Map.of(first, 0L, second, 1L));
        assertThat(submissions(List.of())).isEmpty();
    }

    @Test
    void aSubmissionIsFoundByItsClientUidAndCarriesNoUid() {
        String id = fixture.row("byUid", "{}");
        fixture.legacyItem(id, "CREATE", "UPLOAD", "uploader", null, null);

        assertThat(byClientUid(fixture.clientUid("byUid")))
            .hasValue(read(id));
        assertThat(byClientUid("jrnNoSuch01")).isEmpty();
    }

    @Test
    void anUnknownPayloadSchemaFailsTheRead() {
        String id = fixture.row("schemaTwo", "{}");
        fixture.legacyItem(id, "CREATE", "UPLOAD", "uploader", null, null);
        fixture.item(id, "REVISION", 2, "UPLOAD", "uploader", "{}", "{}");

        assertThatThrownBy(() -> tx.execute(status -> journal.submission(id)))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("payload schema 2");
    }

    // ---------------------------------------------------------------- helpers

    private List<Revision> revisions(String id) {
        return tx.execute(status -> journal.revisions(id));
    }

    private java.util.Optional<Revision> revision(String id, long version) {
        return tx.execute(status -> journal.revision(id, version));
    }

    private Map<String, Long> versions(java.util.Collection<String> ids) {
        return tx.execute(status -> journal.versions(ids));
    }

    private java.util.Optional<Submission> submission(String id) {
        return tx.execute(status -> journal.submission(id));
    }

    private List<Submission> submissions(java.util.Collection<String> ids) {
        return tx.execute(status -> journal.submissions(ids));
    }

    private java.util.Optional<Submission> byClientUid(String clientUid) {
        return tx.execute(status -> journal.submissionByClientUid(clientUid));
    }

    private Submission read(String id) {
        return tx.execute(status -> journal.submission(id)).orElseThrow();
    }

    private List<Entered> entered(String id) {
        return revisions(id).stream().map(revision -> revision.state().entered()).toList();
    }

    private <T> T stored(String id, String column, Class<T> type) {
        return jdbc.queryForObject("SELECT " + column + " FROM data_submission WHERE id = :id", Map.of("id", id), type);
    }

    private OffsetDateTime recordedAt(String id, long version) {
        return jdbc.queryForObject("""
                SELECT recorded_at FROM journal.submission_revision WHERE submission_id = :id AND version = :version""",
            Map.of("id", id, "version", version), OffsetDateTime.class);
    }

    private List<String> storedKinds(String id) {
        return jdbc.queryForList("""
                SELECT kind FROM journal.submission_revision WHERE submission_id = :id ORDER BY version""",
            Map.of("id", id), String.class);
    }

    private static org.assertj.core.groups.Tuple tuple(Object... values) {
        return org.assertj.core.groups.Tuple.tuple(values);
    }
}
