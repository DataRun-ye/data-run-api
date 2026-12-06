package org.nmcpye.datarun.jpa.assignment.service;

import lombok.RequiredArgsConstructor;
import org.nmcpye.datarun.common.exceptions.IllegalQueryException;
import org.nmcpye.datarun.common.feedback.ErrorCode;
import org.nmcpye.datarun.common.feedback.ErrorMessage;
import org.nmcpye.datarun.datatemplateprocessor.ReferenceTemplateCapabilityService;
import org.nmcpye.datarun.jpa.activity.Activity;
import org.nmcpye.datarun.jpa.assignment.Assignment;
import org.nmcpye.datarun.jpa.assignment.repository.AssignmentLock;
import org.nmcpye.datarun.jpa.common.JpaIdentifiableObject;
import org.nmcpye.datarun.jpa.datasubmission.revision.AssignmentRevisionReader;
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
 *   <li>An assignment that has been used keeps its team, org unit and activity (E1124). Used means a submission was
 *       ever made under it, at any of its revisions in the journal (live or deleted now, and wherever a re-send has
 *       moved it since), or any upload held for it can still be released (before a go-live, held or discarded; not a
 *       practice upload). A submission's team is a copy taken at upload, and the published feed reads the
 *       assignment's team (Decision A3), so what the assignment says of its team, org unit and activity must stay
 *       true of the work already done under it, its history included. A handover takes a new assignment. Forms,
 *       name, days, properties and the soft delete may still change.</li>
 * </ul>
 * An incoming team, activity or org unit is compared by id, as the save resolved it, with the assignment's as read
 * under its lock; one the payload leaves out is none, so it changes the assignment.
 *
 * <p><b>Under the assignment lock.</b> The check runs in the save's transaction, after it has locked the assignment's
 * row for change ({@link AssignmentLock}; {@code DefaultAssignmentService.update} takes the lock before it reads the
 * assignment, and the check takes it again, which does not wait). Every upload shares that row before it reads the
 * assignment, until it commits: so the check sees every upload that copied the assignment's team, and no upload
 * copies it again until the save commits.</p>
 */
@Service
@RequiredArgsConstructor
public class AssignmentScopeGuard {

    private final ReferenceTemplateCapabilityService capabilityService;
    private final AssignmentRevisionReader revisions;
    private final HeldSubmissionRepository held;
    private final AssignmentLock lock;

    public void validateScopeUpdate(
        Assignment existing,
        Team incomingTeam,
        Activity incomingActivity,
        OrgUnit incomingOrgUnit,
        Collection<String> incomingForms) {
        if (existing == null) {
            return;
        }
        AssignmentLock.Placement locked = lock.lockForChange(existing.getId(), existing.getUid()).get(existing.getId());
        if (locked == null) {
            throw new IllegalStateException("Assignment " + existing.getUid() + " is gone from the database");
        }
        validateReferenceScope(existing, locked, incomingActivity, incomingOrgUnit, incomingForms);

        boolean changesPlacement = !Objects.equals(locked.teamId(), idOf(incomingTeam))
            || !Objects.equals(locked.activityId(), idOf(incomingActivity))
            || !Objects.equals(locked.orgUnitId(), idOf(incomingOrgUnit));
        if (changesPlacement && used(existing)) {
            throw new IllegalQueryException(new ErrorMessage(ErrorCode.E1124, existing.getUid()));
        }
    }

    /** Any submission ever made under the assignment, or any held upload for it that can still be released. */
    private boolean used(Assignment assignment) {
        return revisions.anyRevisionUnder(assignment.getId()) || held.anyReleasableForAssignment(assignment.getUid());
    }

    private void validateReferenceScope(
        Assignment existing,
        AssignmentLock.Placement locked,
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
            || !Objects.equals(locked.activityId(), idOf(incomingActivity))
            || !Objects.equals(locked.orgUnitId(), idOf(incomingOrgUnit))) {
            throw new IllegalQueryException(
                new ErrorMessage(ErrorCode.E1123, existing.getUid()));
        }
    }

    private static String idOf(JpaIdentifiableObject incoming) {
        return incoming == null ? null : incoming.getId();
    }
}
