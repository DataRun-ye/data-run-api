package org.nmcpye.datarun.web.rest.postgres.assignment;

import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.common.exceptions.IllegalQueryException;
import org.nmcpye.datarun.common.feedback.ErrorCode;
import org.nmcpye.datarun.jpa.assignment.Assignment;
import org.nmcpye.datarun.jpa.assignment.repository.AssignmentRepository;
import org.nmcpye.datarun.jpa.assignment.service.AssignmentService;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * How an assignment save answers the database's refusal: a unique rule of the assignment table is refused with E1125,
 * naming the rule; any other failure is answered as it was. Over HTTP, on every route, AssignmentUniqueRuleIT.
 */
class AssignmentSaveFailureTest {

    private final AssignmentResource resource =
        new AssignmentResource(mock(AssignmentService.class), mock(AssignmentRepository.class));

    @Test
    void thePlacementRuleIsRefusedByName() {
        RuntimeException answer = resource.saveFailure(failure("23505", "uc_assignment_activity_id"), assignment());

        assertThat(answer).isInstanceOf(IllegalQueryException.class);
        assertThat(((IllegalQueryException) answer).getErrorCode()).isEqualTo(ErrorCode.E1125);
        assertThat(answer.getMessage()).isEqualTo("Assignment `assignment1` was not saved: another assignment, live "
            + "or soft-deleted, already has this activity, org unit and team, and the unique rule "
            + "`uc_assignment_activity_id` allows only one. To use a soft-deleted one again, restore it instead");
    }

    /** Two creates of one new uid at once: both find no row, and the later insert hits the uid's rule. */
    @Test
    void theUidRuleIsRefusedByName() {
        RuntimeException answer = resource.saveFailure(failure("23505", "uc_assignment_uid"), assignment());

        assertThat(((IllegalQueryException) answer).getErrorCode()).isEqualTo(ErrorCode.E1125);
        assertThat(answer.getMessage()).contains("already has this uid, and the unique rule `uc_assignment_uid`");
    }

    @Test
    void anotherConstraintsFailureIsAnsweredAsItWas() {
        DataIntegrityViolationException other = failure("23503", "fk_assignment_team_id");

        assertThat(resource.saveFailure(other, assignment())).isSameAs(other);
    }

    private static Assignment assignment() {
        Assignment assignment = new Assignment();
        assignment.setUid("assignment1");
        return assignment;
    }

    private static DataIntegrityViolationException failure(String sqlState, String constraint) {
        return new DataIntegrityViolationException("could not execute statement", new PSQLException(
            new ServerErrorMessage("SERROR\0C" + sqlState + "\0Mviolates constraint \"" + constraint + "\"\0n"
                + constraint + "\0tassignment\0")));
    }
}
