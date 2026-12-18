package org.nmcpye.datarun.jpa.intake;

/** Why an upload is held instead of saved (DataRun-ye/data-run-api#42). */
public enum HoldReason {
    /** Started before its campaign's go-live; see {@link GoLivePolicy}. */
    BEFORE_GO_LIVE,
    /** Sent from a practice session (app 6.1.0+, the practice upload route). */
    PRACTICE,
    /**
     * A changed copy of a stored submission, sent by its creator, who lacks the edit permission on it
     * ({@code StoredSubmissionGuard}). Never applied: kept for admins to see. A release never saves it, since its
     * submission exists, so it marks it superseded; nor does it count as releasable for its assignment.
     */
    CHANGED_WITHOUT_EDIT
}
