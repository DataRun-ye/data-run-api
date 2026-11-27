package org.nmcpye.datarun.jpa.assignment.service;

import lombok.RequiredArgsConstructor;
import org.nmcpye.datarun.common.exceptions.IllegalQueryException;
import org.nmcpye.datarun.common.feedback.ErrorCode;
import org.nmcpye.datarun.common.feedback.ErrorMessage;
import org.nmcpye.datarun.datatemplateprocessor.ReferenceTemplateCapabilityService;
import org.nmcpye.datarun.jpa.activity.Activity;
import org.nmcpye.datarun.jpa.assignment.Assignment;
import org.nmcpye.datarun.jpa.common.JpaIdentifiableObject;
import org.nmcpye.datarun.jpa.datasubmission.repository.DataSubmissionRepository;
import org.nmcpye.datarun.jpa.intake.HeldSubmissionRepository;
import org.nmcpye.datarun.jpa.orgunit.OrgUnit;
import org.nmcpye.datarun.jpa.team.Team;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Objects;
import java.util.Set;

/**
 * What an admin save may change in an existing assignment's scope: its team, activity, org unit and forms.
 * <ul>
 *   <li>A Reference-enabled assignment keeps its activity and org unit, and its Reference forms (E1123).</li>
 *   <li>An assignment that has been used keeps its team, org unit and activity (E1124). Used means any submission,
 *       live or deleted, made under it, or any upload held for it that can still be released (before a go-live, held
 *       or discarded; not a practice upload). A submission's team is a copy taken at upload, and the published feed
 *       reads the assignment's team (Decision A3), so what the assignment says of its team, org unit and activity must
 *       stay true of the work already done under it. A handover takes a new assignment. Forms, name, days,
 *       properties and the soft delete may still change.</li>
 * </ul>
 * An incoming team, activity or org unit is compared by id, as the save resolved it; one the payload leaves out is
 * none, so it changes the assignment.
 */
@Service
@RequiredArgsConstructor
public class AssignmentScopeGuard {

    private final ReferenceTemplateCapabilityService capabilityService;
    private final DataSubmissionRepository submissions;
    private final HeldSubmissionRepository held;

    public void validateScopeUpdate(
        Assignment existing,
        Team incomingTeam,
        Activity incomingActivity,
        OrgUnit incomingOrgUnit,
        Collection<String> incomingForms) {
        if (existing == null) {
            return;
        }
        validateReferenceScope(existing, incomingActivity, incomingOrgUnit, incomingForms);

        boolean changesPlacement = !sameId(existing.getTeam(), incomingTeam)
            || !sameId(existing.getActivity(), incomingActivity)
            || !sameId(existing.getOrgUnit(), incomingOrgUnit);
        if (changesPlacement && used(existing.getUid())) {
            throw new IllegalQueryException(new ErrorMessage(ErrorCode.E1124, existing.getUid()));
        }
    }

    /** Any submission, live or deleted, or any held upload that can still be released, for the assignment. */
    private boolean used(String assignmentUid) {
        return submissions.existsAnyForAssignment(assignmentUid) || held.anyReleasableForAssignment(assignmentUid);
    }

    private void validateReferenceScope(
        Assignment existing,
        Activity incomingActivity,
        OrgUnit incomingOrgUnit,
        Collection<String> incomingForms) {
        Set<String> lockedReferenceForms =
            capabilityService.findReferenceTemplateUidsAcrossVersions(existing.getForms());
        if (lockedReferenceForms.isEmpty()) {
            return;
        }

        boolean removesReferenceForm = incomingForms == null
            || !incomingForms.containsAll(lockedReferenceForms);
        if (removesReferenceForm
            || !sameId(existing.getActivity(), incomingActivity)
            || !sameId(existing.getOrgUnit(), incomingOrgUnit)) {
            throw new IllegalQueryException(
                new ErrorMessage(ErrorCode.E1123, existing.getUid()));
        }
    }

    private static boolean sameId(JpaIdentifiableObject left, JpaIdentifiableObject right) {
        return left == null && right == null
            || left != null && right != null
            && Objects.equals(left.getId(), right.getId());
    }
}
