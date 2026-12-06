package org.nmcpye.datarun.common.exceptions;

import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.TransactionSystemException;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A failure's shape for a log line names the database rule that refused it, never its message or detail, which quote
 * the row. Invented values.
 */
class FailureShapeTest {

    private static final String SECRET = "secret-value-7";

    /**
     * The journal's no-gap guard refuses a revision under its own name (changeset
     * {@code 20261124-c06-submission-revision-no-gap}); its message quotes the submission's id and versions.
     */
    @Test
    void aJournalGuardsRefusalNamesTheGuard() {
        PSQLException refusal = new PSQLException(new ServerErrorMessage("SERROR\0C23000\0"
            + "Msubmission " + SECRET + " revision 4 names previous version 2, but its head is 3\0"
            + "WPL/pgSQL function journal.submission_revision_check_sequence() line 7 at RAISE\0"
            + "nsubmission_revision_no_gap\0"));

        String shape = FailureShape.of(new DataIntegrityViolationException("could not execute statement", refusal));

        assertThat(shape).startsWith("DataIntegrityViolationException < PSQLException, SQLState 23000, "
            + "constraint submission_revision_no_gap").doesNotContain(SECRET).doesNotContain("head is");
    }

    /** The rule's name is found through any wrapper of the database's error, a failed commit's included. */
    @Test
    void aRefusalThroughAnotherWrapperNamesItsRule() {
        PSQLException refusal = new PSQLException(new ServerErrorMessage("SERROR\0C23000\0"
            + "Mjournal.submission_revision is append-only: DELETE refused\0"
            + "nsubmission_revision_append_only\0"));

        String shape = FailureShape.of(new TransactionSystemException("commit failed", refusal));

        assertThat(shape).startsWith("TransactionSystemException < PSQLException, SQLState 23000, "
            + "constraint submission_revision_append_only").doesNotContain("refused");
    }

    @Test
    void aKeyViolationNamesItsConstraintAndNotItsRow() {
        PSQLException refusal = new PSQLException(new ServerErrorMessage("SERROR\0C23505\0"
            + "Mduplicate key value violates unique constraint \"uk_data_submission_uid\"\0"
            + "DKey (uid)=(" + SECRET + ") already exists.\0nuk_data_submission_uid\0tdata_submission\0"));

        String shape = FailureShape.of(new DataIntegrityViolationException("could not execute statement", refusal));

        assertThat(shape).startsWith("DataIntegrityViolationException < PSQLException, SQLState 23505, "
            + "constraint uk_data_submission_uid").doesNotContain(SECRET);
    }

    /** A database failure that names no constraint, and any other failure, keep their shape. */
    @Test
    void withoutAConstraintTheShapeIsAsBefore() {
        assertThat(FailureShape.of(new DataIntegrityViolationException("x", new SQLException(SECRET, "40001"))))
            .startsWith("DataIntegrityViolationException < SQLException, SQLState 40001")
            .doesNotContain("constraint").doesNotContain(SECRET);
        assertThat(FailureShape.of(new IllegalStateException(SECRET))).startsWith("IllegalStateException")
            .doesNotContain("SQLState").doesNotContain("constraint");
    }
}
