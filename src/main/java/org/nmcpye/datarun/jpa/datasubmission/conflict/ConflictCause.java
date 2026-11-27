package org.nmcpye.datarun.jpa.datasubmission.conflict;

/**
 * Why a phone copy was kept aside as a conflict: a fact about the copy, found when it was kept (spec, Conflicts, the
 * cause). {@code ConflictCheck.Analysis.keepAsideCause} chooses between the first two; the table's check
 * {@code ck_conflict_cause} lists all three.
 */
public enum ConflictCause {
    /**
     * A server-side change came after the copy's base version: a move's refused copy and a deleted baseline included,
     * and also when the submission is deleted now.
     */
    SERVER_SIDE_CHANGE,
    /**
     * The submission is deleted now, and no server-side change came after the copy's base version: the rule for a
     * deleted submission alone kept it aside, as for a base that hides the delete (a re-send that landed on the deleted
     * submission while detection was off).
     */
    SUBMISSION_DELETED,
    /** Detection failed, so the copy was kept aside rather than risk applying it. */
    DETECTION_ERROR
}
