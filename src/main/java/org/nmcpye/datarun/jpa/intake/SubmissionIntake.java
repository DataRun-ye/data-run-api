package org.nmcpye.datarun.jpa.intake;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.nmcpye.datarun.jpa.assignment.repository.AssignmentLock;
import org.nmcpye.datarun.jpa.datasubmission.DataSubmission;
import org.nmcpye.datarun.jpa.datasubmission.repository.DataSubmissionRepository;
import org.nmcpye.datarun.jpa.orgunit.OrgUnit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Decides what happens to an upload the server has checked, and keeps the
 * held ones (DataRun-ye/data-run-api#42). The upload path calls it for every
 * submission; a held submission is checked and saved exactly like a real one
 * and then rolled back, so it never reaches the real data, analytics or other
 * phones, and the Reference entries it defines are not created.
 */
@Service
@RequiredArgsConstructor
public class SubmissionIntake {

    private final GoLiveRuleRepository rules;
    private final HeldSubmissionRepository held;
    private final DataSubmissionRepository submissions;
    private final AssignmentLock assignmentLock;

    /**
     * Released uploads are saved and practice uploads held. A live upload is
     * held when it comes before its campaign's go-live (see {@link GoLivePolicy}),
     * unless the submission is already in the real data: an update of real
     * data is never held for a go-live (a creator's change without the edit
     * permission is held by {@link #holdChangeWithoutEdit} instead).
     *
     * @param submission        the submission with its context set from its assignment
     * @param areaChain         the assignment's org unit and its ancestors, nearest first; see {@link #areaChainOf}
     * @param submittedBy       the uploader's login
     * @param submittedByUserId the uploader's durable id ({@code app_user.id})
     */
    public IntakeDecision decide(
        IntakeMode mode,
        DataSubmission submission,
        List<String> areaChain,
        String submittedBy,
        String submittedByUserId,
        Instant receivedAt) {
        if (mode == IntakeMode.RELEASE) {
            return IntakeDecision.save();
        }
        HeldContext context = contextOf(submission, areaChain, submittedBy, submittedByUserId, receivedAt);
        if (mode == IntakeMode.PRACTICE) {
            return IntakeDecision.hold(HoldReason.PRACTICE, null, context);
        }

        Optional<GoLiveRule> rule = GoLivePolicy.applicableRule(
            rules.findByActivity(submission.getActivity()), areaChain, submission.getForm());
        if (rule.isEmpty()
            || !GoLivePolicy.beforeGoLive(rule.get(), submission.getStartEntryTime(), receivedAt)
            || Boolean.TRUE.equals(submissions.existsByUid(submission.getUid()))) {
            return IntakeDecision.save();
        }
        return IntakeDecision.hold(HoldReason.BEFORE_GO_LIVE, rule.get(), context);
    }

    /**
     * A changed copy of a stored submission, sent by its creator, who lacks the edit permission on it: held, never
     * applied ({@link HoldReason#CHANGED_WITHOUT_EDIT}). Only a live upload's, after its checks: the upload asks once
     * it has found that the copy changes the stored state.
     *
     * @param submission the copy, with its context set from its assignment; the other parameters as {@link #decide}'s
     */
    public IntakeDecision holdChangeWithoutEdit(
        DataSubmission submission,
        List<String> areaChain,
        String submittedBy,
        String submittedByUserId,
        Instant receivedAt) {
        return IntakeDecision.hold(HoldReason.CHANGED_WITHOUT_EDIT, null,
            contextOf(submission, areaChain, submittedBy, submittedByUserId, receivedAt));
    }

    private static HeldContext contextOf(
        DataSubmission submission,
        List<String> areaChain,
        String submittedBy,
        String submittedByUserId,
        Instant receivedAt) {
        return new HeldContext(
            submission.getActivity(),
            submission.getOrgUnit(),
            pathOf(areaChain),
            submission.getForm(),
            submission.getFormVersion(),
            submission.getTeam(),
            submission.getAssignment(),
            submittedBy,
            submittedByUserId,
            submission.getStartEntryTime(),
            receivedAt);
    }

    /**
     * Keeps a held upload in its own transaction, after its checked save was rolled back. The transaction first shares
     * the upload's assignment ({@link AssignmentLock}) and reads its team, org unit and activity: an admin save may
     * have changed them after the checked save let go of its share and before this one, and then the upload was
     * checked against a placement the assignment no longer has. So the held upload is kept only with the placement
     * its assignment has, and the share keeps the assignment so until the held upload is kept. After that, a held
     * upload that can still be released keeps it so ({@code AssignmentScopeGuard}); a practice upload does not.
     *
     * @return {@link HoldOutcome#KEPT}; {@link HoldOutcome#FINAL} when the held copy was already released or
     *         superseded (never for {@link HoldReason#CHANGED_WITHOUT_EDIT}, which is kept over a decided copy; see
     *         {@link HeldSubmissionRepository#hold}); {@link HoldOutcome#MOVED} when the assignment's team, org unit or
     *         activity is not the one the upload was checked against. Nothing is kept unless {@code KEPT}.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public HoldOutcome hold(String uid, JsonNode payload, IntakeDecision decision) {
        HeldContext context = decision.context();
        if (context.assignment() != null) {
            Optional<AssignmentLock.CopiedPlacement> checked = Optional.of(
                new AssignmentLock.CopiedPlacement(context.team(), context.orgUnit(), context.activity()));
            if (!assignmentLock.sharedPlacement(context.assignment()).equals(checked)) {
                return HoldOutcome.MOVED;
            }
        }
        return held.hold(uid, decision.holdReason(), decision.rule(), context, payload)
            ? HoldOutcome.KEPT : HoldOutcome.FINAL;
    }

    /**
     * An org unit and its ancestors, nearest first, read from its parents.
     * Not {@link OrgUnit#getPath()}: that getter assigns the mapped path, so
     * calling it in a committing transaction can rewrite the org unit's row.
     */
    public static List<String> areaChainOf(OrgUnit orgUnit) {
        List<String> chain = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (OrgUnit unit = orgUnit; unit != null && seen.add(unit.getUid()); unit = unit.getParent()) {
            chain.add(unit.getUid());
        }
        return chain;
    }

    /** The org unit and its ancestors, nearest first, whether or not the path lists the unit itself. */
    static List<String> areaChain(String orgUnit, String orgUnitPath) {
        List<String> chain = new ArrayList<>(GoLivePolicy.areaChain(orgUnitPath));
        if (orgUnit != null && (chain.isEmpty() || !chain.get(0).equals(orgUnit))) {
            chain.add(0, orgUnit);
        }
        return chain;
    }

    /** A path in the stored form: uids from the root down, comma separated, starting with a comma. */
    static String pathOf(List<String> areaChain) {
        if (areaChain.isEmpty()) {
            return null;
        }
        List<String> rootFirst = new ArrayList<>(areaChain);
        Collections.reverse(rootFirst);
        return "," + String.join(",", rootFirst);
    }
}
