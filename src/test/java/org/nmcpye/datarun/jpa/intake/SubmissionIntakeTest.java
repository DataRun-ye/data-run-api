package org.nmcpye.datarun.jpa.intake;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.jpa.assignment.repository.AssignmentLock;
import org.nmcpye.datarun.jpa.datasubmission.DataSubmission;
import org.nmcpye.datarun.jpa.datasubmission.repository.DataSubmissionRepository;
import org.nmcpye.datarun.jpa.orgunit.OrgUnit;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SubmissionIntakeTest {

    private static final Instant GO_LIVE = Instant.parse("2026-11-21T00:00:00Z");
    private static final Instant BEFORE = Instant.parse("2026-11-19T10:00:00Z");
    private static final Instant AFTER = Instant.parse("2026-11-22T10:00:00Z");
    private static final String PATH = ",country0001,districtX01,village00001";
    private static final List<String> CHAIN = List.of("village00001", "districtX01", "country0001");

    private GoLiveRuleRepository rules;
    private DataSubmissionRepository submissions;
    /** The uploader's durable id, which a held upload keeps beside the login. */
    private static final String FIELD_USER_ID = "01JFIELDUSER00000000000001";

    private SubmissionIntake intake;
    private DataSubmission submission;

    @BeforeEach
    void setUp() {
        rules = mock(GoLiveRuleRepository.class);
        submissions = mock(DataSubmissionRepository.class);
        intake = new SubmissionIntake(rules, mock(HeldSubmissionRepository.class), submissions,
            mock(AssignmentLock.class));

        submission = new DataSubmission();
        submission.setUid("submission1");
        submission.setActivity("campaign001");
        submission.setOrgUnit("village00001");
        submission.setForm("household1");
        submission.setFormVersion("version0001");
        submission.setTeam("team0000001");
        submission.setAssignment("assignment1");
        submission.setStartEntryTime(BEFORE);

        when(rules.findByActivity("campaign001")).thenReturn(List.of(
            new GoLiveRule("ruleCampain", "campaign001", null, null, GO_LIVE, null, "admin", GO_LIVE)));
    }

    @Test
    void anUploadStartedBeforeTheGoLiveIsHeldWithItsContext() {
        IntakeDecision decision = decide(IntakeMode.LIVE);

        assertThat(decision.held()).isTrue();
        assertThat(decision.holdReason()).isEqualTo(HoldReason.BEFORE_GO_LIVE);
        assertThat(decision.rule().uid()).isEqualTo("ruleCampain");
        assertThat(decision.context()).isEqualTo(new HeldContext(
            "campaign001", "village00001", PATH, "household1", "version0001",
            "team0000001", "assignment1", "field-user", FIELD_USER_ID, BEFORE, AFTER));
    }

    @Test
    void anUploadStartedAfterTheGoLiveIsSaved() {
        submission.setStartEntryTime(AFTER);

        assertThat(decide(IntakeMode.LIVE).held()).isFalse();
    }

    @Test
    void anUpdateOfRealDataIsNeverHeld() {
        when(submissions.existsByUid("submission1")).thenReturn(true);

        assertThat(decide(IntakeMode.LIVE).held()).isFalse();
    }

    @Test
    void aCampaignWithoutRulesSavesEverything() {
        when(rules.findByActivity("campaign001")).thenReturn(List.of());

        assertThat(decide(IntakeMode.LIVE).held()).isFalse();
        verify(submissions, never()).existsByUid("submission1");
    }

    @Test
    void practiceIsAlwaysHeldAndReleaseAlwaysSaved() {
        submission.setStartEntryTime(AFTER);

        IntakeDecision practice = decide(IntakeMode.PRACTICE);
        assertThat(practice.holdReason()).isEqualTo(HoldReason.PRACTICE);
        assertThat(practice.rule()).isNull();

        submission.setStartEntryTime(BEFORE);
        assertThat(decide(IntakeMode.RELEASE).held()).isFalse();
    }

    @Test
    void theAreaChainIsReadFromParentsWithoutTouchingTheStoredPath() {
        OrgUnit country = new OrgUnit();
        country.setUid("country0001");
        OrgUnit district = new OrgUnit();
        district.setUid("districtX01");
        district.setParent(country);
        OrgUnit village = new OrgUnit();
        village.setUid("village00001");
        village.setParent(district);
        village.setPath("stale-path");

        assertThat(SubmissionIntake.areaChainOf(village)).isEqualTo(CHAIN);
        assertThat(ReflectionTestUtils.getField(village, "path"))
            .as("OrgUnit.getPath() would overwrite this and Hibernate would write it back")
            .isEqualTo("stale-path");
        assertThat(SubmissionIntake.areaChainOf(null)).isEmpty();
    }

    @Test
    void thePathIsStoredWithTheOrgUnitItselfEvenWhenItWasMissing() {
        assertThat(SubmissionIntake.areaChain("village00001", ",country0001,districtX01"))
            .containsExactly("village00001", "districtX01", "country0001");
        assertThat(SubmissionIntake.pathOf(SubmissionIntake.areaChain("village00001", ",country0001,districtX01")))
            .isEqualTo(PATH);
        assertThat(SubmissionIntake.areaChain("village00001", PATH))
            .containsExactly("village00001", "districtX01", "country0001");
    }

    /** The intake's decision on the submission, uploaded by field-user and received after the go-live. */
    private IntakeDecision decide(IntakeMode mode) {
        return intake.decide(mode, submission, CHAIN, "field-user", FIELD_USER_ID, AFTER);
    }
}
