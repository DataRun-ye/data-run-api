package org.nmcpye.datarun.jpa.datasubmission.revision;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Map;

/**
 * Reads the journal for the assignment guard: whether a submission was ever made under an assignment, at any of its
 * revisions. Once one was, the assignment's team, org unit and activity stay as they are, so that its history stays
 * true of the work done under it ({@code AssignmentScopeGuard}).
 *
 * <p>It runs while the admin's save holds the assignment's row for change, and uploads of that assignment wait for the
 * row under the submission lock's timeout (5 s). So it reads one entry of the journal's index on the stored
 * assignment ({@code idx_submission_revision_assignment_uid}, changeset {@code 20261206-01}), never the journal.</p>
 *
 * <p>It is asked by the assignment's id. Revisions store their assignment by the uid phones send
 * ({@code journal.submission_revision_metadata()}), so its one statement turns the id into that uid, and the uid goes no
 * further.</p>
 */
@Repository
@RequiredArgsConstructor
public class AssignmentRevisionReader {

    /** The statement, as sent; package-private so that its plan is checked as sent. */
    static final String ANY_UNDER = """
        SELECT EXISTS (SELECT 1
                       FROM journal.submission_revision r
                       WHERE r.metadata ->> 'assignment_uid'
                             = (SELECT a.uid FROM assignment a WHERE a.id = :assignmentId))""";

    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Whether any revision of any submission was made under the assignment: a submission was made under it, whether it
     * is live or deleted now, and wherever it has moved since.
     *
     * @param assignmentId the assignment's id; one that names no assignment has none
     */
    public boolean anyRevisionUnder(String assignmentId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(ANY_UNDER, Map.of("assignmentId", assignmentId), Boolean.class));
    }
}
