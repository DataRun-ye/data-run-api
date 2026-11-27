package org.nmcpye.datarun.jpa.assignment.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.common.exceptions.IllegalQueryException;
import org.nmcpye.datarun.datatemplateprocessor.ReferenceTemplateCapabilityService;
import org.nmcpye.datarun.common.feedback.ErrorCode;
import org.nmcpye.datarun.jpa.activity.Activity;
import org.nmcpye.datarun.jpa.assignment.Assignment;
import org.nmcpye.datarun.jpa.assignment.repository.AssignmentLock;
import org.nmcpye.datarun.jpa.datasubmission.repository.DataSubmissionRepository;
import org.nmcpye.datarun.jpa.intake.HeldSubmissionRepository;
import org.nmcpye.datarun.jpa.orgunit.OrgUnit;
import org.nmcpye.datarun.jpa.team.Team;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AssignmentScopeGuardTest {

    private ReferenceTemplateCapabilityService capabilityService;
    private DataSubmissionRepository submissions;
    private HeldSubmissionRepository held;
    private AssignmentLock lock;
    private AssignmentScopeGuard guard;
    private Assignment assignment;
    private Team team;
    private Activity activity;
    private OrgUnit orgUnit;

    @BeforeEach
    void setUp() {
        capabilityService = mock(ReferenceTemplateCapabilityService.class);
        submissions = mock(DataSubmissionRepository.class);
        held = mock(HeldSubmissionRepository.class);
        lock = mock(AssignmentLock.class);
        guard = new AssignmentScopeGuard(capabilityService, submissions, held, lock);

        team = team("team-id");
        activity = activity("activity-id");
        orgUnit = orgUnit("org-unit-id");
        assignment = new Assignment();
        assignment.setId("assignment-id");
        assignment.setUid("assignment1");
        assignment.setForms(Set.of("reference01"));
        assignment.setTeam(team);
        assignment.setActivity(activity);
        assignment.setOrgUnit(orgUnit);
        lockedAs("team-id", "org-unit-id", "activity-id");
    }

    // ---------------------------------------------------------------- Reference-enabled assignments

    @Test
    void referenceAssignmentKeepsOriginalActivityAndOrgUnit() {
        referenceEnabled();

        assertDoesNotThrow(() -> guard.validateScopeUpdate(
            assignment,
            team("team-id"),
            activity("activity-id"),
            orgUnit("org-unit-id"),
            assignment.getForms()));
    }

    @Test
    void referenceAssignmentRejectsScopeChanges() {
        referenceEnabled();

        assertThat(assertThrows(
            IllegalQueryException.class,
            () -> guard.validateScopeUpdate(
                assignment,
                team,
                activity("different-activity"),
                orgUnit,
                assignment.getForms())).getErrorCode()).isEqualTo(ErrorCode.E1123);
    }

    @Test
    void referenceAssignmentRejectsRemovingReferenceForm() {
        referenceEnabled();

        assertThrows(
            IllegalQueryException.class,
            () -> guard.validateScopeUpdate(
                assignment,
                team,
                activity,
                orgUnit,
                Set.of()));
    }

    @Test
    void ordinaryAssignmentKeepsExistingUpdateBehavior() {
        ordinary();

        assertDoesNotThrow(() -> guard.validateScopeUpdate(
            assignment,
            team("different-team"),
            activity("different-activity"),
            orgUnit("different-org-unit"),
            Set.of()));
    }

    // ---------------------------------------------------------------- assignments with submissions

    @Test
    void anAssignmentWithSubmissionsKeepsItsTeamOrgUnitAndActivity() {
        ordinary();
        used();

        assertThat(refusal(team("different-team"), activity, orgUnit)).as("team").isEqualTo(ErrorCode.E1124);
        assertThat(refusal(team, activity, orgUnit("different-org-unit"))).as("org unit").isEqualTo(ErrorCode.E1124);
        assertThat(refusal(team, activity("different-activity"), orgUnit)).as("activity").isEqualTo(ErrorCode.E1124);
        assertThat(refusal(null, activity, orgUnit)).as("a team the payload leaves out").isEqualTo(ErrorCode.E1124);
    }

    /** Forms, name, days, properties and the soft delete stay open; the submissions are not even looked up. */
    @Test
    void anAssignmentWithSubmissionsMayChangeEverythingElse() {
        ordinary();
        used();

        assertDoesNotThrow(() -> guard.validateScopeUpdate(
            assignment, team("team-id"), activity("activity-id"), orgUnit("org-unit-id"), Set.of("another-form")));
        verify(submissions, never()).existsAnyForAssignment(anyString());
        verify(held, never()).anyReleasableForAssignment(anyString());
    }

    /** An upload held for it that can still be released counts as use, as a submission does. */
    @Test
    void aHeldUploadThatCanStillBeReleasedCountsAsUse() {
        ordinary();
        when(submissions.existsAnyForAssignment("assignment1")).thenReturn(false);
        when(held.anyReleasableForAssignment("assignment1")).thenReturn(true);

        assertThat(refusal(team("different-team"), activity, orgUnit)).isEqualTo(ErrorCode.E1124);
    }

    @Test
    void anAssignmentWithoutSubmissionsMayChangeItsTeam() {
        ordinary();
        when(submissions.existsAnyForAssignment("assignment1")).thenReturn(false);
        when(held.anyReleasableForAssignment("assignment1")).thenReturn(false);

        assertDoesNotThrow(() -> guard.validateScopeUpdate(
            assignment, team("different-team"), activity, orgUnit, assignment.getForms()));
    }

    /** A Reference-enabled assignment with submissions still answers E1123 for what that rule covers. */
    @Test
    void theReferenceRuleComesFirst() {
        referenceEnabled();
        used();

        assertThat(refusal(team, activity, orgUnit("different-org-unit"))).isEqualTo(ErrorCode.E1123);
        assertThat(refusal(team("different-team"), activity, orgUnit)).isEqualTo(ErrorCode.E1124);
    }

    // ---------------------------------------------------------------- under the assignment lock

    /** The check locks the assignment's row before it asks whether the assignment has been used. */
    @Test
    void theAssignmentIsLockedBeforeItsUseIsLookedUp() {
        ordinary();
        used();

        assertThat(refusal(team("different-team"), activity, orgUnit)).isEqualTo(ErrorCode.E1124);
        var order = inOrder(lock, submissions);
        order.verify(lock).lockForChange("assignment-id", "assignment1");
        order.verify(submissions).existsAnyForAssignment("assignment1");
    }

    /**
     * The placement compared is the row's as locked, not the one the entity was read with: here another save moved
     * the assignment to another team after the entity was read, so keeping the entity's team is a change.
     */
    @Test
    void theAssignmentIsComparedAsLocked() {
        ordinary();
        used();
        lockedAs("another-team", "org-unit-id", "activity-id");

        assertThat(refusal(team("team-id"), activity, orgUnit)).isEqualTo(ErrorCode.E1124);
        assertDoesNotThrow(() -> guard.validateScopeUpdate(
            assignment, team("another-team"), activity, orgUnit, assignment.getForms()));
    }

    private void lockedAs(String teamId, String orgUnitId, String activityId) {
        when(lock.lockForChange("assignment-id", "assignment1"))
            .thenReturn(Map.of("assignment-id", new AssignmentLock.Placement(teamId, orgUnitId, activityId)));
    }

    private ErrorCode refusal(Team incomingTeam, Activity incomingActivity, OrgUnit incomingOrgUnit) {
        return assertThrows(IllegalQueryException.class, () -> guard.validateScopeUpdate(
            assignment, incomingTeam, incomingActivity, incomingOrgUnit, assignment.getForms())).getErrorCode();
    }

    private void referenceEnabled() {
        when(capabilityService.findReferenceTemplateUidsAcrossVersions(
            assignment.getForms()))
            .thenReturn(Set.of("reference01"));
    }

    private void ordinary() {
        when(capabilityService.findReferenceTemplateUidsAcrossVersions(
            assignment.getForms()))
            .thenReturn(Set.of());
    }

    private void used() {
        when(submissions.existsAnyForAssignment("assignment1")).thenReturn(true);
    }

    private Team team(String id) {
        Team value = new Team();
        value.setId(id);
        return value;
    }

    private Activity activity(String id) {
        Activity value = new Activity();
        value.setId(id);
        return value;
    }

    private OrgUnit orgUnit(String id) {
        OrgUnit value = new OrgUnit();
        value.setId(id);
        return value;
    }
}
