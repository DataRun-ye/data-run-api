package org.nmcpye.datarun.jpa.datasubmission.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.NullNode;
import org.nmcpye.datarun.jpa.datasubmission.DataSubmission;

import java.time.Instant;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * The write side's two questions about a copy of a stored submission, each named for what it answers.
 * <ul>
 *   <li>{@link #saveWrites}, "would the save write?": the save ({@link DefaultDataSubmissionService#upsert}) writes a
 *       stored submission only when it says so, and then exactly what {@link #apply} sets, so the question and the
 *       write read the same fields.</li>
 *   <li>{@link #changesContent}, "did the person change the record's content?": the refusal of a change by a creator
 *       without the edit permission (E4127) asks it, on both upload routes.</li>
 * </ul>
 * They part where the server fills something in: after a rename the save refreshes the labels, a copy whose rows'
 * structure keys differ makes it rewrite the rows, and for an app 5.x copy, whose rows carry no ids, it mints them.
 * Each is a write, and none is a change of content.
 *
 * <p>What the save writes:</p>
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
 *
 * <p>What is content, what the person controls:</p>
 * <ul>
 *   <li>A copy that deletes changes the content of a record not yet deleted. Who may delete is the delete permission's
 *       question, asked before this one.</li>
 *   <li>Any other copy changes it when the values entered, the assignment or the status differ. The values are the
 *       document with rows' structure keys ({@code _id}, {@code _index}, {@code _parentId}, {@code _submissionUid})
 *       left out of rows, the objects that are elements of an array, at any depth. A number is its value, whatever its
 *       spelling ({@code 3} is {@code 3.0}); an object's keys compare as a set, an array's elements in order, and a
 *       JSON null is a value, unlike a missing key.</li>
 *   <li>What the server fills in is not content: the labels and context an upload copies from the assignment (the
 *       activity, the team and its code, the org unit and its code and name), rows' structure keys, and the ids it
 *       mints for rows that carry none. Nor is the deleted flag of a copy that does not delete (the save never
 *       undeletes), the form, its version or the creator.</li>
 * </ul>
 */
public final class SubmissionChange {

    /**
     * A row's structure keys: the phone format repeats them on every row, and the upload mints them for rows that carry
     * none. The normalizer and conflict detection leave out the same four ({@code SubmissionNormalizer}).
     */
    private static final Set<String> ROW_STRUCTURE_KEYS = Set.of("_id", "_index", "_parentId", "_submissionUid");

    private SubmissionChange() {
    }

    /**
     * Would the save write? Whether saving the copy onto the stored submission writes it. Only the save asks it.
     *
     * @param stored the stored submission with the copy's uid, as the save would write it
     * @param copy   the copy as the save would receive it: checked, its context copied from its assignment, and its
     *               missing row ids minted
     */
    static boolean saveWrites(DataSubmission stored, DataSubmission copy) {
        if (deletes(copy)) {
            return !Boolean.TRUE.equals(stored.getDeleted());
        }
        return !sameFields(stored, copy);
    }

    /**
     * Did the person change the record's content? Whether the copy differs from the stored submission in what the
     * person controls: the values entered, the assignment, the status, or a delete.
     *
     * @param stored the stored submission with the copy's uid
     * @param copy   the copy, naming its assignment as the upload resolved it; whether its missing row ids are minted
     *               yet makes no difference
     */
    public static boolean changesContent(DataSubmission stored, DataSubmission copy) {
        if (deletes(copy)) {
            return !Boolean.TRUE.equals(stored.getDeleted());
        }
        return !sameValues(stored.getFormData(), copy.getFormData())
            || !Objects.equals(stored.getAssignment(), copy.getAssignment())
            || !Objects.equals(stored.getStatus(), copy.getStatus());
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

    /** Whether two documents hold the same values; no document is a JSON null. */
    private static boolean sameValues(JsonNode stored, JsonNode copy) {
        return sameValues(stored == null ? NullNode.getInstance() : stored,
            copy == null ? NullNode.getInstance() : copy, false);
    }

    /**
     * As deep as the documents nest, which the JSON parser bounds for both, as it bounds the save's own equality.
     *
     * @param row whether the nodes are rows, elements of an array, whose structure keys are left out
     */
    private static boolean sameValues(JsonNode a, JsonNode b, boolean row) {
        if (a.isNumber() && b.isNumber()) {
            return a.decimalValue().compareTo(b.decimalValue()) == 0;
        }
        if (a.getNodeType() != b.getNodeType()) {
            return false;
        }
        if (a.isObject()) {
            Set<String> keys = valueKeys(a, row);
            if (!keys.equals(valueKeys(b, row))) {
                return false;
            }
            for (String key : keys) {
                if (!sameValues(a.get(key), b.get(key), false)) {
                    return false;
                }
            }
            return true;
        }
        if (a.isArray()) {
            if (a.size() != b.size()) {
                return false;
            }
            for (int i = 0; i < a.size(); i++) {
                if (!sameValues(a.get(i), b.get(i), true)) {
                    return false;
                }
            }
            return true;
        }
        return a.equals(b);
    }

    private static Set<String> valueKeys(JsonNode object, boolean row) {
        Set<String> keys = new HashSet<>();
        object.fieldNames().forEachRemaining(name -> {
            if (!row || !ROW_STRUCTURE_KEYS.contains(name)) {
                keys.add(name);
            }
        });
        return keys;
    }
}
