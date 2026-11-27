package org.nmcpye.datarun.jpa.intake;

/** What became of an upload the intake was asked to keep held ({@link SubmissionIntake#hold}). */
public enum HoldOutcome {
    /** Kept: the held upload is this copy now. */
    KEPT,
    /** Not kept: its held copy was released or superseded meanwhile, so its uid is real data by now. */
    FINAL,
    /**
     * Not kept: the assignment's team, org unit or activity changed after the upload was checked against them, in the
     * moment between its checked save and its hold. The upload is to be checked again, against the assignment as it is.
     */
    MOVED
}
