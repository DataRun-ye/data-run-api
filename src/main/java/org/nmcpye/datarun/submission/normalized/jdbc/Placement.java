package org.nmcpye.datarun.submission.normalized.jdbc;

/**
 * What a submission is tied to, as ids, after decision A3 (owner, 2026-11-27, N46): its activity, its subject, and the
 * assignment the work was done under, with that assignment's team ({@link PlacementJdbcResolver}). This record and its
 * resolver are the one place the model of placement lives.
 *
 * @param activityId   the activity's id, or {@code null} when the stored activity names none
 * @param subjectType  what the submission is about, by type: {@link #ORG_UNIT} for all of today's data; {@code null}
 *                     when no subject resolves
 * @param subjectId    the id of the subject, in the table its type names; {@code null} with the type
 * @param assignmentId the id of the assignment the work was done under, or {@code null} when the stored assignment
 *                     names none
 * @param teamId       the assignment's team, read from the assignment when the placement is resolved (a submission
 *                     stores no team under A3); {@code null} without an assignment
 */
public record Placement(String activityId, String subjectType, String subjectId, String assignmentId, String teamId) {

    /** A subject that is an org unit, which is also the place: {@code public.org_unit}. */
    public static final String ORG_UNIT = "ORG_UNIT";

    /** Whether the placement can be published: its activity resolved, the one part A3 requires. */
    public boolean publishable() {
        return activityId != null;
    }
}
