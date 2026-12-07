package org.nmcpye.datarun.jpa.datasubmission.conflict;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Attribution;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Command;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Entered;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Kind;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Revision;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.State;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongFunction;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Conflict detection's decision on plain values alone (spec, Conflicts): revisions, states and copies, with no
 * database, no submission entity and no access snapshot. Invented values.
 */
class ConflictDecisionTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String UPLOADER = "user1";
    private static final String OTHER = "user2";

    // ---------------------------------------------------------------- uploader with a base of their own

    @Test
    void anUnchangedReSendAfterAServerSideChangeIsAnsweredBeforeTheChecks() {
        ConflictCheck check = decide(copy("first"), stored("edited", false, false),
            List.of(upload(0, UPLOADER), edit(1)), Map.of(0L, state("first"), 1L, state("edited")));

        assertThat(check.answeredBeforeChecks()).isTrue();
    }

    @Test
    void aChangedCopyAfterAServerSideChangeIsKeptAside() {
        ConflictCheck.Analysis analysis = analyse(copy("changed"), stored("edited", false, false),
            List.of(upload(0, UPLOADER), edit(1)), Map.of(0L, state("first"), 1L, state("edited")));
        ConflictCheck check = ConflictCheck.analysed(null, context(copy("changed"), stored("edited", false, false)),
            analysis);

        assertThat(analysis.ownBase()).isTrue();
        assertThat(analysis.base()).isZero();
        assertThat(analysis.serverSideChange()).isTrue();
        assertThat(check.answeredBeforeChecks()).isFalse();
        assertThat(check.afterChecks()).isEqualTo(ConflictCheck.Outcome.KEEP_ASIDE);
    }

    @Test
    void withoutAServerSideChangeAChangedCopyApplies() {
        ConflictCheck check = decide(copy("changed"), stored("second", false, false),
            List.of(upload(0, UPLOADER), upload(1, UPLOADER)), Map.of(1L, state("second")));

        assertThat(check.answeredBeforeChecks()).isFalse();
        assertThat(check.afterChecks()).isEqualTo(ConflictCheck.Outcome.APPLY);
    }

    /**
     * Another user's plain upload after the uploader's own, an admin's v1 re-send for one, is no server-side change
     * (spec §7, step 4): the uploader's changed copy applies over it, and an unchanged one changes nothing.
     */
    @Test
    void anotherUsersPlainUploadIsNoServerSideChange() {
        List<Revision> reSentByAnother = List.of(upload(0, UPLOADER), upload(1, OTHER));
        StoredState corrected = stored("corrected", false, false);

        ConflictCheck.Analysis analysis = analyse(copy("changed"), corrected, reSentByAnother,
            Map.of(0L, state("first")));
        assertThat(analysis.base()).isZero();
        assertThat(analysis.serverSideChange()).isFalse();
        ConflictCheck changed = ConflictCheck.analysed(null, context(copy("changed"), corrected), analysis);
        assertThat(changed.afterChecks()).isEqualTo(ConflictCheck.Outcome.APPLY);
        assertThat(changed.cause()).isNull();

        assertThat(decide(copy("first"), corrected, reSentByAnother, Map.of(0L, state("first")))
            .answeredBeforeChecks()).as("unchanged").isTrue();
    }

    /** The form version is not compared, since an update never writes it: the copy kept is the same copy. */
    @Test
    void aCopyNamingAnotherFormVersionWithTheSameDataIsTheCopyKept() {
        PhoneCopy copy = new PhoneCopy(UploadRoute.VERSIONED, item("changed", "version2"), state("changed"), false);
        ConflictDetection.Facts open = new ConflictDetection.Facts(List.of(upload(0, UPLOADER), edit(1)), Set.of(),
            Optional.of(item("changed", "version1").toString()), Optional.empty());

        assertThat(ConflictDetection.analysis(context(copy, stored("edited", false, false)), open,
            states(Map.of(0L, state("first"), 1L, state("edited")))).open()).isEqualTo(ConflictCheck.OpenCopy.SAME);
    }

    // ---------------------------------------------------------------- uploader without a base of their own

    @Test
    void anUploaderWithoutABaseIsComparedFromTheFirstRevision() {
        List<Revision> created = List.of(upload(0, OTHER));
        List<Revision> edited = List.of(upload(0, OTHER), edit(1));

        ConflictCheck.Analysis analysis = analyse(copy("first"), stored("first", false, false), created, Map.of());
        assertThat(analysis.ownBase()).isFalse();
        assertThat(analysis.base()).as("the first revision").isZero();
        assertThat(decide(copy("first"), stored("first", false, false), created, Map.of()).afterChecks())
            .as("equal to the current state").isEqualTo(ConflictCheck.Outcome.NOTHING);
        assertThat(decide(copy("changed"), stored("first", false, false), created, Map.of()).afterChecks())
            .isEqualTo(ConflictCheck.Outcome.APPLY);
        assertThat(decide(copy("first"), stored("edited", false, false), edited,
            Map.of(0L, state("first"), 1L, state("edited"))).afterChecks())
            .as("equal to the first revision, but a server-side change since")
            .isEqualTo(ConflictCheck.Outcome.KEEP_ASIDE);
    }

    @Test
    void aCreatorsLiveBaselineIsTheirBase() {
        List<Revision> baselineOnly = List.of(baseline(3, false));

        assertThat(analyse(copy("first"), stored("first", false, true), baselineOnly, Map.of(3L, state("first")))
            .ownBase()).isTrue();
        assertThat(analyse(copy("first"), stored("first", false, false), baselineOnly, Map.of()).ownBase())
            .as("not the creator").isFalse();
    }

    /**
     * A revision the uploader's phone did not make is a server-side change only if it changed the compared state,
     * whatever its command (journal-guards re-check, item 11). One that changed nothing the comparison reads, such as
     * one that changed only a form-version label or a label that follows the assignment, leaves nothing for the copy to
     * conflict with: the uploader's changed copy applies. The same revision with another document keeps it aside.
     */
    @Test
    void aServerSideRevisionIsAServerSideChangeOnlyIfItChangedTheComparedState() {
        Map<String, Revision> serverSide = new LinkedHashMap<>();
        serverSide.put("an edit", edit(1));
        serverSide.put("a move", move(1));
        serverSide.put("a split", byAdmin(1, "SPLIT"));
        serverSide.put("a restore", byAdmin(1, "RESTORE"));
        serverSide.put("another uploader's accept", revision(1, "CONFLICT_ACCEPT", "admin1", OTHER, false));

        serverSide.forEach((name, revision) -> {
            List<Revision> revisions = List.of(upload(0, UPLOADER), revision);
            StoredState unchangedState = stored("first", false, false);
            ConflictCheck.Analysis unchanged = analyse(copy("changed"), unchangedState, revisions,
                Map.of(0L, state("first"), 1L, state("first")));
            assertThat(unchanged.serverSideChange()).as("%s that changed nothing compared", name).isFalse();
            assertThat(ConflictCheck.analysed(null, context(copy("changed"), unchangedState), unchanged).afterChecks())
                .as("%s that changed nothing compared", name).isEqualTo(ConflictCheck.Outcome.APPLY);

            StoredState changedState = stored("second", false, false);
            ConflictCheck.Analysis changed = analyse(copy("changed"), changedState, revisions,
                Map.of(0L, state("first"), 1L, state("second")));
            assertThat(changed.serverSideChange()).as("%s that changed the document", name).isTrue();
            assertThat(ConflictCheck.analysed(null, context(copy("changed"), changedState), changed).afterChecks())
                .as("%s that changed the document", name).isEqualTo(ConflictCheck.Outcome.KEEP_ASIDE);
        });
    }

    /**
     * A server-side revision that only gave rows their ids changes nothing compared, since rows' structure keys are
     * left out of the comparison: no server-side change, and the uploader's base stays their upload.
     */
    @Test
    void aServerSideRevisionOfRowStructureKeysAloneIsNoServerSideChange() {
        ComparedState withoutIds = new ComparedState(rows(false), false, "assignment1", null);
        ComparedState withIds = new ComparedState(rows(true), false, "assignment1", null);
        List<Revision> edited = List.of(upload(0, UPLOADER), edit(1));
        StoredState stored = new StoredState("submission1-id", 1, rows(true).toString(), false, "assignment1", null,
            true);

        ConflictCheck.Analysis analysis = analyse(copy("changed"), stored, edited, Map.of(0L, withoutIds, 1L, withIds));

        assertThat(analysis.serverSideChange()).isFalse();
        assertThat(analysis.base()).isZero();
    }

    /**
     * The rule holds for deletes too. A gap repair's deleted baseline after a re-send that landed on the deleted
     * submission, recording the same state, changed nothing compared: no server-side change, and the copy is kept
     * aside only because the submission is deleted now. With another document it is a server-side change.
     */
    @Test
    void aDeletedBaselineThatChangedNothingComparedIsNoServerSideChange() {
        List<Revision> revisions = List.of(upload(0, UPLOADER), adminDelete(1), upload(2, UPLOADER),
            revision(3, "GAP_REPAIR", null, null, true));
        StoredState deletedNow = new StoredState("submission1-id", 3, document("re-sent").toString(), true,
            "assignment1", null, false);

        ConflictCheck unchanged = decide(copy("changed"), deletedNow, revisions,
            Map.of(2L, deletedState("re-sent"), 3L, deletedState("re-sent")));
        assertThat(unchanged.afterChecks()).isEqualTo(ConflictCheck.Outcome.KEEP_ASIDE);
        assertThat(unchanged.cause()).isEqualTo(ConflictCause.SUBMISSION_DELETED);

        assertThat(decide(copy("changed"), deletedNow, revisions,
            Map.of(2L, deletedState("re-sent"), 3L, deletedState("found deleted"))).cause())
            .isEqualTo(ConflictCause.SERVER_SIDE_CHANGE);
    }

    /** Deleted before the journal began: the deleted first baseline counts for every uploader, its creator included. */
    @Test
    void aDeletedFirstBaselineIsAServerSideChangeForEveryUploader() {
        ConflictCheck.Analysis analysis = analyse(copy("first"), stored("first", true, true),
            List.of(baseline(3, true)), Map.of());

        assertThat(analysis.ownBase()).isFalse();
        assertThat(analysis.serverSideChange()).isTrue();
        assertThat(decide(copy("first"), stored("first", true, true), List.of(baseline(3, true)), Map.of())
            .afterChecks()).isEqualTo(ConflictCheck.Outcome.KEEP_ASIDE);
    }

    /**
     * Under 6.5.6 a re-send onto a deleted submission wrote an UPLOAD revision onto it: a base after the delete. A
     * changed copy of a submission deleted now is kept aside whatever the base; an unchanged one changes nothing.
     */
    @Test
    void aChangedCopyOfADeletedSubmissionIsKeptAsideWhateverTheBase() {
        List<Revision> uploadedOntoTheDeleted = List.of(upload(0, UPLOADER), adminDelete(1), upload(2, UPLOADER));
        Map<Long, ComparedState> states = Map.of(2L, deletedState("re-sent"));

        ConflictCheck changed = decide(copy("changed"), stored("re-sent", true, false), uploadedOntoTheDeleted, states);
        assertThat(changed.answeredBeforeChecks()).isFalse();
        assertThat(changed.afterChecks()).isEqualTo(ConflictCheck.Outcome.KEEP_ASIDE);

        PhoneCopy unchanged = new PhoneCopy(UploadRoute.VERSIONED, item("re-sent", "version1"),
            deletedState("re-sent"), false);
        assertThat(decide(unchanged, stored("re-sent", true, false), uploadedOntoTheDeleted, states)
            .answeredBeforeChecks()).as("an unchanged copy").isTrue();
        assertThat(decide(copy("changed"), stored("second", false, false),
            List.of(upload(0, UPLOADER), upload(1, UPLOADER)), Map.of(1L, state("second"))).afterChecks())
            .as("a live submission").isEqualTo(ConflictCheck.Outcome.APPLY);
    }

    // ---------------------------------------------------------------- the move rule and an open conflict

    @Test
    void anAccessRefusalIsKeptAsideOnlyAfterAMoveSinceTheUploadersOwnBase() {
        List<Revision> moved = List.of(upload(0, UPLOADER), move(1));
        Map<Long, ComparedState> movedStates = Map.of(0L, state("first"), 1L, moved("first"));
        ConflictCheck afterAMove = decide(copy("changed"), stored("first", false, false), moved, movedStates);

        assertThat(afterAMove.keepsAsideOnRefusal(AccessRefusal.OUT_OF_SCOPE)).isTrue();
        assertThat(afterAMove.keepsAsideOnRefusal(AccessRefusal.FORM_NOT_PERMITTED)).isTrue();
        assertThat(afterAMove.keepsAsideOnRefusal(null)).as("any other refusal").isFalse();
        assertThat(decide(copy("changed"), stored("edited", false, false), List.of(upload(0, UPLOADER), edit(1)),
            Map.of(0L, state("first"), 1L, state("edited"))).keepsAsideOnRefusal(AccessRefusal.OUT_OF_SCOPE))
            .as("no move").isFalse();
        assertThat(decide(copy("changed"), stored("first", false, false), List.of(upload(0, OTHER), move(1)),
            movedStates).keepsAsideOnRefusal(AccessRefusal.OUT_OF_SCOPE)).as("no base of their own").isFalse();
    }

    /** While a conflict of theirs is open, it comes first: even an unchanged re-send replaces its copy. */
    @Test
    void anOpenConflictComesFirst() {
        StoredState stored = stored("edited", false, false);
        List<Revision> revisions = List.of(upload(0, UPLOADER), edit(1));
        PhoneCopy unchanged = copy("first");
        ConflictDetection.Facts openWithAnother = new ConflictDetection.Facts(revisions, Set.of(),
            Optional.of(item("changed", "version1").toString()), Optional.empty());

        ConflictCheck.Analysis analysis = ConflictDetection.analysis(context(unchanged, stored), openWithAnother,
            states(Map.of(0L, state("first"), 1L, state("edited"))));
        ConflictCheck check = ConflictCheck.analysed(null, context(unchanged, stored), analysis);

        assertThat(analysis.open()).isEqualTo(ConflictCheck.OpenCopy.DIFFERENT);
        assertThat(check.answeredBeforeChecks()).isFalse();
        assertThat(check.afterChecks()).isEqualTo(ConflictCheck.Outcome.KEEP_ASIDE);
        assertThat(ConflictDetection.analysis(context(unchanged, stored), new ConflictDetection.Facts(revisions,
                Set.of(), Optional.of(item("first", "version1").toString()), Optional.empty()),
            states(Map.of(0L, state("first"), 1L, state("edited")))).open()).isEqualTo(ConflictCheck.OpenCopy.SAME);
    }

    @Test
    void aFailedDetectionKeepsTheCopyAsideAndLetsEveryRefusalStand() {
        ConflictCheck failed = ConflictCheck.failed(context(copy("changed"), stored("first", false, false)), null);

        assertThat(failed.answeredBeforeChecks()).isFalse();
        assertThat(failed.keepsAsideOnRefusal(AccessRefusal.OUT_OF_SCOPE)).isFalse();
        assertThat(failed.afterChecks()).isEqualTo(ConflictCheck.Outcome.KEEP_ASIDE);
        assertThat(ConflictCheck.OFF.afterChecks()).isEqualTo(ConflictCheck.Outcome.APPLY);
    }

    // ---------------------------------------------------------------- the cause a conflict records

    /** A server-side change after the base is the cause, also when the submission is deleted now. */
    @Test
    void aServerSideChangeAfterTheBaseIsTheCause() {
        assertThat(decide(copy("changed"), stored("edited", false, false), List.of(upload(0, UPLOADER), edit(1)),
            Map.of(0L, state("first"), 1L, state("edited"))).cause()).as("an edit")
            .isEqualTo(ConflictCause.SERVER_SIDE_CHANGE);
        assertThat(decide(copy("changed"), stored("first", true, false), List.of(upload(0, UPLOADER), adminDelete(1)),
            Map.of(0L, state("first"), 1L, deletedState("first"))).cause())
            .as("an admin delete after the base, the submission deleted now")
            .isEqualTo(ConflictCause.SERVER_SIDE_CHANGE);
        assertThat(decide(copy("first"), stored("first", true, true), List.of(baseline(3, true)), Map.of()).cause())
            .as("a deleted first baseline").isEqualTo(ConflictCause.SERVER_SIDE_CHANGE);
        ConflictCheck moved = decide(copy("changed"), stored("first", false, false),
            List.of(upload(0, UPLOADER), move(1)), Map.of(0L, state("first"), 1L, moved("first")));
        assertThat(moved.keepsAsideOnRefusal(AccessRefusal.OUT_OF_SCOPE)).isTrue();
        assertThat(moved.cause()).as("a move, its refused copy kept aside").isEqualTo(ConflictCause.SERVER_SIDE_CHANGE);
    }

    /**
     * Deleted now, the uploader's base at the head: a re-send that landed on the deleted submission while detection
     * was off. No server-side change came after the base, so the delete alone keeps the copy aside, and that is the
     * cause recorded.
     */
    @Test
    void theSubmissionDeletedNowWithNoServerSideChangeAfterTheBaseIsTheCause() {
        List<Revision> uploadedOntoTheDeleted = List.of(upload(0, UPLOADER), adminDelete(1), upload(2, UPLOADER));
        StoredState atTheBase = new StoredState("submission1-id", 2, document("re-sent").toString(), true,
            "assignment1", null, false);

        ConflictCheck.Analysis analysis = analyse(copy("changed"), atTheBase, uploadedOntoTheDeleted,
            Map.of(2L, deletedState("re-sent")));
        ConflictCheck check = ConflictCheck.analysed(null, context(copy("changed"), atTheBase), analysis);

        assertThat(analysis.base()).as("the base is the head").isEqualTo(atTheBase.version());
        assertThat(analysis.serverSideChange()).isFalse();
        assertThat(check.afterChecks()).isEqualTo(ConflictCheck.Outcome.KEEP_ASIDE);
        assertThat(check.cause()).isEqualTo(ConflictCause.SUBMISSION_DELETED);

        List<Revision> deletedByThePhone = List.of(upload(0, UPLOADER),
            revision(1, "UPLOAD", UPLOADER, null, true));
        assertThat(decide(copy("changed"), stored("first", true, false), deletedByThePhone,
            Map.of(1L, deletedState("first"))).cause()).as("the phone's own delete is the base")
            .isEqualTo(ConflictCause.SUBMISSION_DELETED);
    }

    @Test
    void aFailedDetectionRecordsADetectionError() {
        assertThat(ConflictCheck.failed(context(copy("changed"), stored("first", true, false)), null).cause())
            .isEqualTo(ConflictCause.DETECTION_ERROR);
    }

    /**
     * With neither, there is no cause: the copy applies, or only the uploader's open conflict keeps it aside, and the
     * cause it was opened with stays. A copy that replaces an open conflict's copy has its cause found again.
     */
    @Test
    void withNeitherThereIsNoCauseAndAReplacingCopyHasItsCauseFoundAgain() {
        assertThat(decide(copy("changed"), stored("second", false, false),
            List.of(upload(0, UPLOADER), upload(1, UPLOADER)), Map.of(1L, state("second"))).cause())
            .as("applies").isNull();

        ConflictDetection.Facts openOnALiveSubmission = new ConflictDetection.Facts(List.of(upload(0, UPLOADER)),
            Set.of(), Optional.of(item("kept", "version1").toString()), Optional.empty());
        ConflictCheck live = ConflictCheck.analysed(null, context(copy("changed"), stored("first", false, false)),
            ConflictDetection.analysis(context(copy("changed"), stored("first", false, false)),
                openOnALiveSubmission, states(Map.of(0L, state("first")))));
        assertThat(live.afterChecks()).as("only the open conflict keeps it aside")
            .isEqualTo(ConflictCheck.Outcome.KEEP_ASIDE);
        assertThat(live.cause()).isNull();

        ConflictDetection.Facts openOnADeletedSubmission = new ConflictDetection.Facts(
            List.of(upload(0, UPLOADER), adminDelete(1), upload(2, UPLOADER)), Set.of(),
            Optional.of(item("kept", "version1").toString()), Optional.empty());
        assertThat(ConflictCheck.analysed(null, context(copy("changed"), stored("re-sent", true, false)),
            ConflictDetection.analysis(context(copy("changed"), stored("re-sent", true, false)),
                openOnADeletedSubmission, states(Map.of(2L, deletedState("re-sent"))))).cause())
            .as("a replacing copy of a submission deleted now").isEqualTo(ConflictCause.SUBMISSION_DELETED);

        assertThat(ConflictCheck.OFF.cause()).as("detection did not run").isNull();
    }

    // ---------------------------------------------------------------- values

    private static ConflictCheck decide(PhoneCopy copy, StoredState stored, List<Revision> revisions,
                                        Map<Long, ComparedState> states) {
        return ConflictCheck.analysed(null, context(copy, stored), analyse(copy, stored, revisions, states));
    }

    private static ConflictCheck.Analysis analyse(PhoneCopy copy, StoredState stored, List<Revision> revisions,
                                                  Map<Long, ComparedState> states) {
        return ConflictDetection.analysis(context(copy, stored),
            new ConflictDetection.Facts(revisions, Set.of(), Optional.empty(), Optional.empty()), states(states));
    }

    private static LongFunction<ComparedState> states(Map<Long, ComparedState> states) {
        return version -> {
            ComparedState state = states.get(version);
            if (state == null) {
                throw new IllegalStateException("No state at revision " + version);
            }
            return state;
        };
    }

    private static ConflictDetection.Context context(PhoneCopy copy, StoredState stored) {
        return new ConflictDetection.Context(copy, stored, UPLOADER);
    }

    private static JsonNode document(String name) {
        ObjectNode main = JSON.createObjectNode().put("name", name);
        return JSON.createObjectNode().set("main", main);
    }

    private static ComparedState state(String name) {
        return new ComparedState(document(name), false, "assignment1", null);
    }

    private static ObjectNode item(String name, String formVersion) {
        ObjectNode item = JSON.createObjectNode().put("uid", "submission1").put("formVersion", formVersion)
            .put("assignment", "assignment1").put("deleted", false);
        item.set("formData", document(name));
        return item;
    }

    private static PhoneCopy copy(String name) {
        return new PhoneCopy(UploadRoute.VERSIONED, item(name, "version1"), state(name), false);
    }

    private static StoredState stored(String name, boolean deleted, boolean uploaderIsCreator) {
        return new StoredState("submission1-id", 1, document(name).toString(), deleted, "assignment1", null,
            uploaderIsCreator);
    }

    /** A revision as the journal reads it: what the decision reads of it is its command, who, and deleted. */
    private static Revision revision(long version, String command, String actor, String onBehalfOf, boolean deleted) {
        Command recorded = Command.valueOf(command);
        return new Revision(version, recorded, recorded.recordsABaseline() ? Kind.BASELINE : Kind.UPDATE, null,
            new Attribution(actor, onBehalfOf, null), new State(null, null, null, null, null, deleted, Entered.NONE,
            null));
    }

    private static Revision upload(long version, String actor) {
        return revision(version, "UPLOAD", actor, null, false);
    }

    private static Revision edit(long version) {
        return revision(version, "EDIT", "admin1", null, false);
    }

    private static Revision adminDelete(long version) {
        return revision(version, "ADMIN_DELETE", "admin1", null, true);
    }

    private static ComparedState deletedState(String name) {
        return new ComparedState(document(name), true, "assignment1", null);
    }

    /** The state after a move to another assignment, the document unchanged. */
    private static ComparedState moved(String name) {
        return new ComparedState(document(name), false, "assignment2", null);
    }

    private static Revision move(long version) {
        return revision(version, "MOVE", "admin1", null, false);
    }

    /** One of submission review's changing methods, by an admin, the submission live afterwards. */
    private static Revision byAdmin(long version, String command) {
        return revision(version, command, "admin1", null, false);
    }

    /** A document with two rows, with their structure keys or without. */
    private static JsonNode rows(boolean withIds) {
        ObjectNode main = JSON.createObjectNode();
        var households = main.putArray("households");
        for (int i = 1; i <= 2; i++) {
            ObjectNode row = households.addObject().put("count", i);
            if (withIds) {
                row.put("_id", "01HROW00000000000000000000".substring(0, 25) + i).put("_index", i);
            }
        }
        return JSON.createObjectNode().set("main", main);
    }

    private static Revision baseline(long version, boolean deleted) {
        return revision(version, "MIGRATION", null, null, deleted);
    }
}
