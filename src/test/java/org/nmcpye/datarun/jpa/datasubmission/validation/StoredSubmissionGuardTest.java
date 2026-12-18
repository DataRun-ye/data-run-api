package org.nmcpye.datarun.jpa.datasubmission.validation;

import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.common.enumeration.FormPermission;
import org.nmcpye.datarun.common.exceptions.IllegalQueryException;
import org.nmcpye.datarun.common.feedback.ErrorCode;
import org.nmcpye.datarun.jpa.accessfilter.AssignmentFormAccessService;
import org.nmcpye.datarun.jpa.assignment.Assignment;
import org.nmcpye.datarun.jpa.assignment.repository.AssignmentRepository;
import org.nmcpye.datarun.jpa.datasubmission.DataSubmission;
import org.nmcpye.datarun.jpa.datasubmission.validation.StoredSubmissionGuard.Verdict;
import org.nmcpye.datarun.jpa.team.Team;
import org.nmcpye.datarun.security.CurrentUserDetails;
import org.nmcpye.datarun.userdetail.UserFormAccess;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StoredSubmissionGuardTest {

    private static final String OWN_TEAM = "team0000001";
    private static final String OTHER_TEAM = "team0000002";
    private static final String FORM = "form0000001";
    private static final String OTHER_FORM = "form0000002";
    private static final String SUBMISSION = "submit00001";
    /** The worker's durable id, and a teammate's. */
    private static final String WORKER_ID = "01JWORKER00000000000000001";
    private static final String TEAMMATE_ID = "01JTEAMMATE0000000000000001";

    private final AssignmentRepository assignments = mock(AssignmentRepository.class);
    private final StoredSubmissionGuard guard =
        new StoredSubmissionGuard(assignments, new AssignmentFormAccessService());
    /** The stored record the upload's transaction locked, or null for a new submission. */
    private DataSubmission stored;

    @Test
    void aNewSubmissionIsNotChecked() {
        assertThat(guard.check(incoming(FORM, false), null, user(FormPermission.ADD_SUBMISSIONS)))
            .isEqualTo(Verdict.APPLY);
        verifyNoInteractions(assignments);
    }

    /** Its creator, with add only, may send their record again, but only as it is stored: the caller enforces it. */
    @Test
    void theCreatorWithoutEditMayOnlyRepeatTheirRecord() {
        stored(FORM, assignment("assignOwn01", OWN_TEAM));

        assertThat(guard.check(incoming(FORM, false), stored, user(FormPermission.ADD_SUBMISSIONS)))
            .isEqualTo(Verdict.UNCHANGED_ONLY);
    }

    @Test
    void theCreatorWithEditMayChangeTheirRecord() {
        stored(FORM, assignment("assignOwn01", OWN_TEAM));

        assertThat(guard.check(incoming(FORM, false), stored,
            user(FormPermission.ADD_SUBMISSIONS, FormPermission.EDIT_SUBMISSIONS))).isEqualTo(Verdict.APPLY);
        assertThat(guard.check(incoming(FORM, false), stored, user(FormPermission.EDIT_SUBMISSIONS)))
            .as("edit alone lets them send it").isEqualTo(Verdict.APPLY);
    }

    /** As deleting takes either delete permission: whoever may change others' records may change their own. */
    @Test
    void theCreatorWithEditFromUsersMayChangeTheirRecord() {
        stored(FORM, assignment("assignOwn01", OWN_TEAM));

        assertThat(guard.check(incoming(FORM, false), stored,
            user(FormPermission.ADD_SUBMISSIONS, FormPermission.EDIT_SUBMISSIONS_FROM_USERS)))
            .isEqualTo(Verdict.APPLY);
    }

    /** Edit is read where the record is stored, as every other check of the stored record is. */
    @Test
    void editIsReadOnTheStoredRecordsAssignment() {
        stored(FORM, assignment("assignOwn01", OWN_TEAM));
        CurrentUserDetails user = mock(CurrentUserDetails.class);
        when(user.getUsername()).thenReturn("worker");
        when(user.getId()).thenReturn(WORKER_ID);
        when(user.getUserTeamsUIDs()).thenReturn(Set.of(OWN_TEAM));
        when(user.getFormAccess()).thenReturn(List.of(access(FORM, FormPermission.ADD_SUBMISSIONS),
            UserFormAccess.builder().team(OTHER_TEAM).form(FORM).permissions(Set.of(FormPermission.EDIT_SUBMISSIONS))
                .build()));

        assertThat(guard.check(incoming(FORM, false), stored, user)).isEqualTo(Verdict.UNCHANGED_ONLY);
    }

    @Test
    void aRecordNeverChangesForm() {
        stored(OTHER_FORM, assignment("assignOwn01", OWN_TEAM));

        assertThatThrownBy(() -> guard.check(incoming(FORM, false), stored, user(FormPermission.ADD_SUBMISSIONS)))
            .isInstanceOf(IllegalQueryException.class)
            .extracting("errorCode").isEqualTo(ErrorCode.E4123);
    }

    @Test
    void aRecordOfAnotherTeamCannotBeChanged() {
        stored(FORM, assignment("assignOth01", OTHER_TEAM));

        assertThatThrownBy(() -> guard.check(incoming(FORM, true), stored, user(FormPermission.ADD_SUBMISSIONS)))
            .isInstanceOf(IllegalQueryException.class)
            .extracting("errorCode").isEqualTo(ErrorCode.E4124);
    }

    @Test
    void aRecordWhereTheUserMayNotSubmitThatFormCannotBeChanged() {
        stored(FORM, assignment("assignOwn01", OWN_TEAM));
        CurrentUserDetails user = mock(CurrentUserDetails.class);
        when(user.getUserTeamsUIDs()).thenReturn(Set.of(OWN_TEAM));
        when(user.getFormAccess()).thenReturn(List.of(access(OTHER_FORM, FormPermission.ADD_SUBMISSIONS)));

        assertThatThrownBy(() -> guard.check(incoming(FORM, false), stored, user))
            .isInstanceOf(IllegalQueryException.class)
            .extracting("errorCode").isEqualTo(ErrorCode.E4124);
    }

    @Test
    void deletingNeedsTheDeletePermission() {
        stored(FORM, assignment("assignOwn01", OWN_TEAM));

        assertThatThrownBy(() -> guard.check(incoming(FORM, true), stored, user(FormPermission.ADD_SUBMISSIONS)))
            .isInstanceOf(IllegalQueryException.class)
            .extracting("errorCode").isEqualTo(ErrorCode.E4125);
        assertThat(guard.check(incoming(FORM, true), stored,
            user(FormPermission.ADD_SUBMISSIONS, FormPermission.DELETE_SUBMISSIONS)))
            .as("a delete is the delete permission's, edit or not").isEqualTo(Verdict.APPLY);
    }

    @Test
    void changingAnotherUsersRecordNeedsEditFromUsers() {
        stored(FORM, assignment("assignOwn01", OWN_TEAM), "teammate");

        assertThatThrownBy(() -> guard.check(incoming(FORM, false), stored, user(FormPermission.ADD_SUBMISSIONS)))
            .isInstanceOf(IllegalQueryException.class)
            .extracting("errorCode").isEqualTo(ErrorCode.E4126);
        assertThat(guard.check(incoming(FORM, false), stored,
            user(FormPermission.ADD_SUBMISSIONS, FormPermission.EDIT_SUBMISSIONS_FROM_USERS)))
            .isEqualTo(Verdict.APPLY);
        assertThatThrownBy(() -> guard.check(incoming(FORM, false), stored,
            user(FormPermission.ADD_SUBMISSIONS, FormPermission.EDIT_SUBMISSIONS)))
            .as("edit is for one's own records").isInstanceOf(IllegalQueryException.class)
            .extracting("errorCode").isEqualTo(ErrorCode.E4126);
    }

    @Test
    void deletingAnotherUsersRecordNeedsDeleteFromUsers() {
        stored(FORM, assignment("assignOwn01", OWN_TEAM), "teammate");

        assertThatThrownBy(() -> guard.check(incoming(FORM, true), stored,
            user(FormPermission.ADD_SUBMISSIONS, FormPermission.DELETE_SUBMISSIONS)))
            .isInstanceOf(IllegalQueryException.class)
            .extracting("errorCode").isEqualTo(ErrorCode.E4125);
        assertThatCode(() -> guard.check(incoming(FORM, true), stored,
            user(FormPermission.ADD_SUBMISSIONS, FormPermission.DELETE_SUBMISSIONS_FROM_USERS)))
            .doesNotThrowAnyException();
    }

    @Test
    void aRecordWithoutAKnownCreatorCountsAsAnotherUsers() {
        stored(FORM, assignment("assignOwn01", OWN_TEAM), null);

        assertThatThrownBy(() -> guard.check(incoming(FORM, false), stored, user(FormPermission.ADD_SUBMISSIONS)))
            .isInstanceOf(IllegalQueryException.class)
            .extracting("errorCode").isEqualTo(ErrorCode.E4126);
    }

    @Test
    void theCreatorMatchesTheLoginWhateverItsCase() {
        stored(FORM, assignment("assignOwn01", OWN_TEAM), "WORKER");

        assertThat(guard.check(incoming(FORM, false), stored, user(FormPermission.ADD_SUBMISSIONS)))
            .as("their own record, not another user's").isEqualTo(Verdict.UNCHANGED_ONLY);
    }

    /**
     * The creator test the guard and conflict detection share, for a record without a creator id: the login, whatever
     * its case; unknown is no one.
     */
    @Test
    void withoutACreatorIdTheCreatorIsTheLoginThatFirstSentIt() {
        CurrentUserDetails worker = user(FormPermission.ADD_SUBMISSIONS);
        DataSubmission record = new DataSubmission();

        record.setCreatedBy("Worker");
        assertThat(StoredSubmissionGuard.madeBy(record, worker)).isTrue();
        record.setCreatedBy("teammate");
        assertThat(StoredSubmissionGuard.madeBy(record, worker)).isFalse();
        record.setCreatedBy(null);
        assertThat(StoredSubmissionGuard.madeBy(record, worker)).isFalse();
    }

    /** By id: a renamed login is still the creator, and another user is never, whatever the stored login says. */
    @Test
    void theCreatorIsTheUserWithTheStoredIdWhateverTheirLoginIsNow() {
        CurrentUserDetails worker = user(FormPermission.ADD_SUBMISSIONS);
        DataSubmission record = new DataSubmission();
        record.setCreatedByUserId(WORKER_ID);

        record.setCreatedBy("worker-before-the-rename");
        assertThat(StoredSubmissionGuard.madeBy(record, worker)).as("the worker, renamed since").isTrue();

        record.setCreatedByUserId(TEAMMATE_ID);
        record.setCreatedBy("worker");
        assertThat(StoredSubmissionGuard.madeBy(record, worker))
            .as("a teammate's record, though its login is the worker's now").isFalse();
    }

    @Test
    void aRenamedCreatorEditsTheirOwnRecordWithoutTheOthersPermission() {
        stored(FORM, assignment("assignOwn01", OWN_TEAM), "worker-before-the-rename");
        stored.setCreatedByUserId(WORKER_ID);

        assertThat(guard.check(incoming(FORM, false), stored,
            user(FormPermission.ADD_SUBMISSIONS, FormPermission.EDIT_SUBMISSIONS))).isEqualTo(Verdict.APPLY);
        assertThat(guard.check(incoming(FORM, false), stored, user(FormPermission.ADD_SUBMISSIONS)))
            .as("their own record, not another user's").isEqualTo(Verdict.UNCHANGED_ONLY);
    }

    @Test
    void anotherUsersRecordNeedsTheOthersPermissionEvenUnderTheWorkersLogin() {
        stored(FORM, assignment("assignOwn01", OWN_TEAM), "worker");
        stored.setCreatedByUserId(TEAMMATE_ID);

        assertThatThrownBy(() -> guard.check(incoming(FORM, false), stored, user(FormPermission.ADD_SUBMISSIONS)))
            .isInstanceOf(IllegalQueryException.class)
            .extracting("errorCode").isEqualTo(ErrorCode.E4126);
    }

    @Test
    void administratorsAreNotChecked() {
        CurrentUserDetails administrator = mock(CurrentUserDetails.class);
        when(administrator.isSuper()).thenReturn(true);
        stored(FORM, assignment("assignOth01", OTHER_TEAM));

        assertThat(guard.check(incoming(FORM, true), stored, administrator)).isEqualTo(Verdict.APPLY);
        assertThat(guard.check(incoming(FORM, false), stored, administrator)).isEqualTo(Verdict.APPLY);
        verifyNoInteractions(assignments);
    }

    private void stored(String form, Assignment assignment) {
        stored(form, assignment, "worker");
    }

    private void stored(String form, Assignment assignment, String createdBy) {
        stored = new DataSubmission();
        stored.setUid(SUBMISSION);
        stored.setForm(form);
        stored.setCreatedBy(createdBy);
        stored.setAssignment(assignment.getUid());
        when(assignments.findByUid(assignment.getUid())).thenReturn(Optional.of(assignment));
    }

    private DataSubmission incoming(String form, boolean deleted) {
        DataSubmission incoming = new DataSubmission();
        incoming.setUid(SUBMISSION);
        incoming.setForm(form);
        incoming.setDeleted(deleted);
        return incoming;
    }

    private Assignment assignment(String uid, String teamUid) {
        Team team = new Team();
        team.setUid(teamUid);
        Assignment assignment = new Assignment();
        assignment.setUid(uid);
        assignment.setTeam(team);
        assignment.setForms(Set.of(FORM, OTHER_FORM));
        return assignment;
    }

    private CurrentUserDetails user(FormPermission... permissions) {
        CurrentUserDetails user = mock(CurrentUserDetails.class);
        when(user.getUsername()).thenReturn("worker");
        when(user.getId()).thenReturn(WORKER_ID);
        when(user.getUserTeamsUIDs()).thenReturn(Set.of(OWN_TEAM));
        when(user.getFormAccess()).thenReturn(List.of(access(FORM, permissions)));
        return user;
    }

    private UserFormAccess access(String form, FormPermission... permissions) {
        return UserFormAccess.builder().team(OWN_TEAM).form(form).permissions(Set.of(permissions)).build();
    }
}
