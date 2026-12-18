package org.nmcpye.datarun.jpa.datasubmission.service;

import org.nmcpye.datarun.jpa.datasubmission.DataSubmission;

import java.time.Instant;
import java.util.Objects;

/**
 * What saving a copy onto its stored submission changes: the write side's answer to "would the save write?". The save
 * ({@link DefaultDataSubmissionService#upsert}) writes a stored submission only when {@link #saveWrites} says so, and
 * then exactly what {@link #apply} sets, so the question and the write read the same fields.
 * <ul>
 *   <li>A copy that deletes ({@code deleted=true}) changes a stored submission that is not deleted yet: it marks it
 *       deleted, with the time, and keeps its values. Onto a deleted submission it changes nothing.</li>
 *   <li>Any other copy changes the stored submission when one of the fields it replaces differs, compared as the
 *       entities hold them: the document by Jackson's equality (every key at any depth, rows' ids and indexes
 *       included, and a number by its node type as well as its value; key order aside), and the activity, the
 *       assignment, the team, the org unit, the status, and the org unit's code and name and the team's code, which an
 *       upload copies from the assignment. It never undeletes: the deleted flag is neither compared nor written.</li>
 *   <li>The form, its version and the creator are never written to a stored submission, so they never count.</li>
 * </ul>
 */
public final class SubmissionChange {

    private SubmissionChange() {
    }

    /**
     * Would the save write? Whether saving the copy onto the stored submission writes it.
     *
     * @param stored the stored submission with the copy's uid, as the save would write it
     * @param copy   the copy as the save would receive it: checked, its context copied from its assignment, and its
     *               missing row ids minted
     */
    public static boolean saveWrites(DataSubmission stored, DataSubmission copy) {
        if (deletes(copy)) {
            return !Boolean.TRUE.equals(stored.getDeleted());
        }
        return !sameFields(stored, copy);
    }

    /** Sets on the stored submission what saving the copy changes; call it only when {@link #saveWrites} is true. */
    static void apply(DataSubmission stored, DataSubmission copy, Instant now) {
        if (deletes(copy)) {
            stored.setDeleted(true);
            stored.setDeletedAt(now);
            return;
        }
        stored.setFormData(copy.getFormData() == null ? null : copy.getFormData().deepCopy());
        stored.setActivity(copy.getActivity());
        stored.setAssignment(copy.getAssignment());
        stored.setTeam(copy.getTeam());
        stored.setOrgUnit(copy.getOrgUnit());
        stored.setStatus(copy.getStatus());
        stored.setOrgUnitCode(copy.getOrgUnitCode());
        stored.setOrgUnitName(copy.getOrgUnitName());
        stored.setTeamCode(copy.getTeamCode());
    }

    private static boolean deletes(DataSubmission copy) {
        return Boolean.TRUE.equals(copy.getDeleted());
    }

    private static boolean sameFields(DataSubmission stored, DataSubmission copy) {
        return Objects.equals(stored.getFormData(), copy.getFormData())
            && Objects.equals(stored.getActivity(), copy.getActivity())
            && Objects.equals(stored.getAssignment(), copy.getAssignment())
            && Objects.equals(stored.getTeam(), copy.getTeam())
            && Objects.equals(stored.getOrgUnit(), copy.getOrgUnit())
            && Objects.equals(stored.getStatus(), copy.getStatus())
            && Objects.equals(stored.getOrgUnitCode(), copy.getOrgUnitCode())
            && Objects.equals(stored.getOrgUnitName(), copy.getOrgUnitName())
            && Objects.equals(stored.getTeamCode(), copy.getTeamCode());
    }
}
