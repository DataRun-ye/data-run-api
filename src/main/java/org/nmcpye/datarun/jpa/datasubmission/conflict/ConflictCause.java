package org.nmcpye.datarun.jpa.datasubmission.conflict;

/**
 * Why a phone copy was kept aside as a conflict: a fact about that copy, found when it was kept (spec, Conflicts, the
 * cause and the base version). The copy that opens a conflict records it, and so does a later copy kept aside for a
 * reason of its own; a later copy that only the open conflict keeps aside leaves it. So the cause need not be about the
 * copy the conflict holds now, whose base {@code base_version} gives: the two are never read as a pair.
 * {@code ConflictCheck.Analysis.keepAsideCause} chooses between the first two; the table's check
 * {@code ck_conflict_cause} lists all three.
 */
public enum ConflictCause {
    /**
     * A server-side change came after the copy's base version: a move's refused copy and a deleted baseline included,
     * and also when the submission is deleted now.
     */
    SERVER_SIDE_CHANGE,
    /** The submission is deleted now, and no server-side change came after the copy's base version. */
    SUBMISSION_DELETED,
    /** Detection failed, so the copy was kept aside rather than risk applying it. */
    DETECTION_ERROR
}
