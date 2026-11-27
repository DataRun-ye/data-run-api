package org.nmcpye.datarun.jpa.assignment.service;

import lombok.RequiredArgsConstructor;
import org.nmcpye.datarun.common.exceptions.IllegalQueryException;
import org.nmcpye.datarun.common.feedback.ErrorCode;
import org.nmcpye.datarun.common.feedback.ErrorMessage;
import org.nmcpye.datarun.datatemplateprocessor.ReferenceTemplateCapabilityService;
import org.nmcpye.datarun.jpa.activity.Activity;
import org.nmcpye.datarun.jpa.assignment.Assignment;
import org.nmcpye.datarun.jpa.orgunit.OrgUnit;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Objects;
import java.util.Set;

/**
 * What an admin save may change in an existing assignment's scope: its activity, org unit and forms. A
 * Reference-enabled assignment keeps its activity and org unit, and its Reference forms (E1123).
 */
@Service
@RequiredArgsConstructor
public class AssignmentScopeGuard {

    private final ReferenceTemplateCapabilityService capabilityService;

    public void validateScopeUpdate(
        Assignment existing,
        Activity incomingActivity,
        OrgUnit incomingOrgUnit,
        Collection<String> incomingForms) {
        if (existing == null) {
            return;
        }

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

    private boolean sameId(Activity left, Activity right) {
        return left == null && right == null
            || left != null && right != null
            && Objects.equals(left.getId(), right.getId());
    }

    private boolean sameId(OrgUnit left, OrgUnit right) {
        return left == null && right == null
            || left != null && right != null
            && Objects.equals(left.getId(), right.getId());
    }
}
