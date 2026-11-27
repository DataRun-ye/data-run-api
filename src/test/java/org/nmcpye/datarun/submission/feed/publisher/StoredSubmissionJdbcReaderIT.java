package org.nmcpye.datarun.submission.feed.publisher;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.submission.feed.publisher.FeedFixture.Ids;
import org.nmcpye.datarun.submission.normalized.jdbc.Placement;
import org.nmcpye.datarun.submission.normalized.jdbc.StoredSubmissionJdbcReader;
import org.nmcpye.datarun.submission.normalized.jdbc.StoredSubmissionJdbcReader.Head;
import org.nmcpye.datarun.submission.normalized.jdbc.StoredSubmissionJdbcReader.HeadVersion;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.submission.feed.publisher.FeedFixture.ACTIVITY_ID;
import static org.nmcpye.datarun.submission.feed.publisher.FeedFixture.ACTIVITY_UID;
import static org.nmcpye.datarun.submission.feed.publisher.FeedFixture.ASSIGNMENT_ID;
import static org.nmcpye.datarun.submission.feed.publisher.FeedFixture.ASSIGNMENT_UID;
import static org.nmcpye.datarun.submission.feed.publisher.FeedFixture.FORM_ID;
import static org.nmcpye.datarun.submission.feed.publisher.FeedFixture.MISSING_ACTIVITY_UID;
import static org.nmcpye.datarun.submission.feed.publisher.FeedFixture.MISSING_ASSIGNMENT_UID;
import static org.nmcpye.datarun.submission.feed.publisher.FeedFixture.ORG_UNIT_ID;
import static org.nmcpye.datarun.submission.feed.publisher.FeedFixture.ORG_UNIT_UID;
import static org.nmcpye.datarun.submission.feed.publisher.FeedFixture.TEAM_ID;
import static org.nmcpye.datarun.submission.feed.publisher.FeedFixture.VERSION_2_ID;
import static org.nmcpye.datarun.submission.feed.publisher.FeedFixture.document;
import static org.nmcpye.datarun.submission.feed.publisher.FeedFixture.row;

/**
 * The stored-submission read seam (submission.normalized.jdbc) on submissions written the way the application writes
 * them: a head by id and in a batch, with its placement resolved to ids in the one place that resolves it, and a pass
 * over every submission's head version in pages. It lives with the feed's fixture, which writes such submissions.
 */
@FeedPublisherIntegrationTest
class StoredSubmissionJdbcReaderIT {

    @Autowired
    private StoredSubmissionJdbcReader reader;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Value("${spring.datasource.url}")
    private String url;

    @Value("${spring.datasource.username}")
    private String username;

    @Value("${spring.datasource.password}")
    private String password;

    private FeedFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new FeedFixture(jdbc, transactionManager, url, username, password);
        fixture.ensureConfiguration();
        fixture.clean();
    }

    @AfterEach
    void tearDown() {
        fixture.clean();
    }

    private <T> T read(Supplier<T> reading) {
        return new TransactionTemplate(transactionManager).execute(status -> reading.get());
    }

    @Test
    void aHeadIsTheNewestRevisionWithTheStoredColumnsItLeavesOutAndItsPlacementAsIds() {
        Ids submission = fixture.create(document("first", 1, row("r1", "a")));
        fixture.update(submission, document("second", 2, row("r1", "b")));

        Head head = read(() -> reader.head(submission.id())).orElseThrow();

        assertThat(head.version()).isEqualTo(1);
        assertThat(head.deleted()).isFalse();
        assertThat(head.submission().id()).isEqualTo(submission.id());
        assertThat(head.submission().formId()).as("the stored form uid, as its id").isEqualTo(FORM_ID);
        assertThat(head.submission().formVersionId()).as("the pinned version uid, as its id").isEqualTo(VERSION_2_ID);
        assertThat(head.submission().formData()).contains("second").doesNotContain("first");
        assertThat(head.placement()).as("decision A3: activity, subject, assignment and the assignment's team")
            .isEqualTo(new Placement(ACTIVITY_ID, Placement.ORG_UNIT, ORG_UNIT_ID, ASSIGNMENT_ID, TEAM_ID));
        assertThat(head.placement().publishable()).isTrue();
        assertThat(head.createdAt()).isNotNull();
        assertThat(head.enteredStartAt()).isBefore(head.enteredEndAt());
        assertThat(head.changedAt()).isNotNull();

        fixture.delete(submission);
        assertThat(read(() -> reader.head(submission.id())).orElseThrow())
            .satisfies(deleted -> assertThat(deleted.version()).isEqualTo(2))
            .satisfies(deleted -> assertThat(deleted.deleted()).isTrue());
    }

    /**
     * A placement uid that names nothing leaves its part missing: an activity, the one part decision A3 requires, makes
     * the placement unpublishable; an org unit leaves no subject; an assignment leaves no assignment and no team.
     */
    @Test
    void aPlacementUidThatNamesNothingLeavesItsPartMissing() {
        Ids noActivity = FeedFixture.nextIds();
        fixture.createPlaced(noActivity, document("no activity", 1), MISSING_ACTIVITY_UID, ORG_UNIT_UID,
            ASSIGNMENT_UID);
        Ids noOrgUnit = FeedFixture.nextIds();
        fixture.createPlaced(noOrgUnit, document("no org unit", 1), ACTIVITY_UID, "fpOrgUnitNo", ASSIGNMENT_UID);
        Ids noAssignment = FeedFixture.nextIds();
        fixture.createPlaced(noAssignment, document("no assignment", 1), ACTIVITY_UID, ORG_UNIT_UID,
            MISSING_ASSIGNMENT_UID);

        assertThat(placement(noActivity))
            .isEqualTo(new Placement(null, Placement.ORG_UNIT, ORG_UNIT_ID, ASSIGNMENT_ID, TEAM_ID))
            .satisfies(placement -> assertThat(placement.publishable()).isFalse());
        assertThat(placement(noOrgUnit)).isEqualTo(new Placement(ACTIVITY_ID, null, null, ASSIGNMENT_ID, TEAM_ID))
            .satisfies(placement -> assertThat(placement.publishable()).isTrue());
        assertThat(placement(noAssignment))
            .isEqualTo(new Placement(ACTIVITY_ID, Placement.ORG_UNIT, ORG_UNIT_ID, null, null))
            .satisfies(placement -> assertThat(placement.publishable()).isTrue());
    }

    /**
     * Decision A3 stores no team: the placement's team is its assignment's, read when the head is read, whatever team
     * the submission still stores.
     */
    @Test
    void theTeamIsTheAssignmentsAtTheReadNotTheOneTheSubmissionStores() {
        Ids submission = fixture.create(document("handed over", 1));
        fixture.execute("""
            INSERT INTO team (id, uid, code, name, activity_id, disabled, form_permissions, created_by)
            VALUES ('fp-team-2', 'fpTeam00002', 'FPT2', 'fp team 2', 'fp-activity', false, '[]'::jsonb, 'fp-test')
            ON CONFLICT (id) DO NOTHING""", Map.of());
        fixture.execute("UPDATE assignment SET team_id = 'fp-team-2' WHERE id = :id", Map.of("id", ASSIGNMENT_ID));
        try {
            assertThat(placement(submission).teamId()).isEqualTo("fp-team-2");
        } finally {
            fixture.execute("UPDATE assignment SET team_id = :team WHERE id = :id",
                Map.of("team", TEAM_ID, "id", ASSIGNMENT_ID));
            fixture.execute("DELETE FROM team WHERE id = 'fp-team-2'", Map.of());
        }
    }

    /**
     * The creator by user id: the user with exactly the stored login, else the one user whose login matches it ignoring
     * case. A stored creator matching no login, or several ignoring case, has none, as for the submissions migrated
     * from MongoDB.
     */
    @Test
    void theCreatorIsTheUserWhoseLoginTheStoredCreatorIs() {
        Ids otherCase = fixture.create(document("other case", 1));
        Ids exact = fixture.create(document("exact", 1));
        fixture.creator(exact, "fp-actor");
        Ids noLogin = fixture.create(document("no login", 1));
        fixture.creator(noLogin, "a-login-no-longer-there");
        Ids ambiguous = fixture.create(document("ambiguous", 1));
        fixture.creator(ambiguous, "Fp-Twin");
        fixture.execute("""
            INSERT INTO app_user (id, uid, login, password_hash, activated, lang_key, created_by)
            VALUES ('fp-twin-1', 'fpTwin00001', 'fp-twin', 'x', true, 'en', 'fp-test'),
                   ('fp-twin-2', 'fpTwin00002', 'FP-TWIN', 'x', true, 'en', 'fp-test')""", Map.of());
        try {
            assertThat(read(() -> reader.head(otherCase.id())).orElseThrow().createdByUserId())
                .as("the login in other case").isEqualTo(FeedFixture.ACTOR_ID);
            assertThat(read(() -> reader.head(exact.id())).orElseThrow().createdByUserId())
                .as("the exact login").isEqualTo(FeedFixture.ACTOR_ID);
            assertThat(read(() -> reader.head(noLogin.id())).orElseThrow().createdByUserId())
                .as("no login matches").isNull();
            assertThat(read(() -> reader.head(ambiguous.id())).orElseThrow().createdByUserId())
                .as("two logins match ignoring case, none exactly").isNull();
        } finally {
            fixture.execute("DELETE FROM app_user WHERE id IN ('fp-twin-1', 'fp-twin-2')", Map.of());
        }
    }

    private Placement placement(Ids submission) {
        return read(() -> reader.head(submission.id())).orElseThrow().placement();
    }

    @Test
    void headsAreReadInBatchesAndASubmissionWithoutARevisionHasNone() {
        Ids first = fixture.create(document("first", 1));
        Ids second = fixture.create(document("second", 1));
        Ids withoutRevision = FeedFixture.nextIds();
        fixture.execute("""
            INSERT INTO data_submission (id, uid, template_uid, template_version_uid, assignment_uid, activity_uid,
                                         team_uid, org_unit_uid, form_data, lock_version, created_by, created_date,
                                         deleted)
            VALUES (:id, :uid, 'fpForm00001', 'fpFormVer02', 'fpAssign001', 'fpActivity1', 'fpTeam00001',
                    'fpOrgUnit01', '{}'::jsonb, 0, 'fp-test', timezone('UTC', now()), false)""",
            Map.of("id", withoutRevision.id(), "uid", withoutRevision.uid()));

        List<Head> heads = read(() -> reader.heads(List.of(first.id(), second.id(), withoutRevision.id())));
        assertThat(heads).extracting(head -> head.submission().id())
            .containsExactlyInAnyOrder(first.id(), second.id());
        assertThat(read(() -> reader.head(withoutRevision.id()))).isEmpty();

        List<HeadVersion> page = read(() -> reader.headVersionsAfter(FeedFixture.ID_PREFIX, 1000)).stream()
            .filter(head -> head.submissionId().startsWith(FeedFixture.ID_PREFIX)).toList();
        assertThat(page).extracting(HeadVersion::submissionId)
            .containsExactly(first.id(), second.id(), withoutRevision.id());
        assertThat(page).extracting(HeadVersion::version).containsExactly(0L, 0L, null);
        assertThat(page).extracting(HeadVersion::formId).containsOnly(FORM_ID);
        assertThat(read(() -> reader.headVersionsAfter(first.id(), 1))).extracting(HeadVersion::submissionId)
            .containsExactly(second.id());
    }
}
