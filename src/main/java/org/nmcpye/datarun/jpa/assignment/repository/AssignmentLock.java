package org.nmcpye.datarun.jpa.assignment.repository;

import org.nmcpye.datarun.common.exceptions.DatabaseFailures;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Types;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The assignment lock. It makes the rule of {@code AssignmentScopeGuard} (E1124: a used assignment keeps its team, org
 * unit and activity) hold by construction: no submission or held upload is ever saved with a copy of a team, org unit
 * or activity its assignment no longer has.
 * <ul>
 *   <li>An admin save of an existing assignment locks its row for change ({@code FOR UPDATE}) before it reads the
 *       assignment or asks whether it has been used, and keeps the lock until the save commits
 *       ({@link #lockForChange}).</li>
 *   <li>Every transaction that writes a submission or a held upload shares its assignment's row ({@code FOR KEY
 *       SHARE}, the lock a foreign key takes) before it reads the assignment, and keeps the share until it commits
 *       ({@link #share}, {@link #sharedPlacement}). Shares never wait for each other, so uploads under one assignment
 *       run side by side.</li>
 * </ul>
 * A share and a change wait for each other. So an upload either commits before the change asks whether the assignment
 * has been used, and the change is refused, or reads the assignment after the change commits, and copies the new
 * team or is refused for access. The change must be an explicit {@code FOR UPDATE}: Hibernate issues its pessimistic
 * write lock on PostgreSQL as {@code FOR NO KEY UPDATE}, which a share does not wait for. A change made with SQL
 * outside the API takes no lock and asks nothing; integrity check 13 counts what it leaves.
 *
 * <p>Lock order, so that no two transactions wait for each other in a circle: an upload item takes the submission
 * lock ({@code SubmissionLock}), then its assignment's share, and no lock after them; a held upload's own transaction
 * takes only the share, then writes the held row; an admin save takes only the assignment's lock, on several rows in
 * id order, and then reads and writes nothing an upload locks. A held release replays an upload, so it takes the same
 * two locks in the same order, under an assignment its held row already keeps from changing.</p>
 *
 * <p>Waits are bounded as the submission lock's: each method first sets {@code lock_timeout} for the rest of its
 * transaction to {@code datarun.submissions.lock-timeout} (5 s unless set), which an upload item's submission lock has
 * already set. A wait past the bound fails with SQLState 55P03, raised as a {@link CannotAcquireLockException}: an
 * upload item fails as it does on the submission lock, and an admin save answers 409. Both locks need a transaction,
 * since outside one a lock is let go at once.</p>
 */
@Component
public class AssignmentLock {

    /** A locked assignment's team, org unit and activity, by id. */
    public record Placement(String teamId, String orgUnitId, String activityId) {
    }

    /** An assignment's team, org unit and activity, by the uids an upload copies into its submission. */
    public record CopiedPlacement(String team, String orgUnit, String activity) {
    }

    /** SQLState of a lock wait that passed {@code lock_timeout}. */
    private static final String LOCK_NOT_AVAILABLE = "55P03";

    private final NamedParameterJdbcTemplate jdbc;
    private final Duration timeout;

    public AssignmentLock(
        NamedParameterJdbcTemplate jdbc,
        @Value("${datarun.submissions.lock-timeout:5s}") Duration timeout) {
        this.jdbc = jdbc;
        this.timeout = timeout;
    }

    /**
     * Locks for change, until the transaction ends, the assignment with this id and the one with this uid (an admin
     * save finds an assignment by its id, else by its uid), in id order. Locking a row this transaction already holds
     * does not wait.
     *
     * @return each locked row's team, org unit and activity, by assignment id, as committed when the lock was granted
     */
    public Map<String, Placement> lockForChange(String id, String uid) {
        bound();
        Map<String, Placement> locked = new LinkedHashMap<>();
        bounded(() -> {
            jdbc.query("""
                    SELECT id, team_id, org_unit_id, activity_id FROM assignment
                    WHERE id = :id OR uid = :uid
                    ORDER BY id
                    FOR UPDATE""",
                new MapSqlParameterSource().addValue("id", id, Types.VARCHAR).addValue("uid", uid, Types.VARCHAR),
                row -> {
                    locked.put(row.getString("id"), new Placement(
                        row.getString("team_id"), row.getString("org_unit_id"), row.getString("activity_id")));
                });
            return null;
        });
        return locked;
    }

    /**
     * Shares, until the transaction ends, the row of the assignment with this uid.
     *
     * @return the assignment's id, or empty when no assignment has the uid, or the uid is null
     */
    public Optional<String> share(String uid) {
        bound();
        if (uid == null) {
            return Optional.empty();
        }
        List<String> ids = bounded(() -> jdbc.queryForList("SELECT id FROM assignment WHERE uid = :uid FOR KEY SHARE",
            new MapSqlParameterSource("uid", uid), String.class));
        return ids.stream().findFirst();
    }

    /**
     * Shares the row of the assignment with this uid, as {@link #share} does, then reads its team, org unit and
     * activity uids. The read is a statement of its own, so it sees the row as committed when the share was granted:
     * a locking read that waited for a change reads the changed row again, but not the rows joined to it. The share
     * keeps an admin save from changing the three until the transaction ends.
     *
     * @return the placement, or empty when no assignment has the uid
     */
    public Optional<CopiedPlacement> sharedPlacement(String uid) {
        return share(uid).map(id -> jdbc.queryForObject("""
                SELECT t.uid AS team_uid, o.uid AS org_unit_uid, c.uid AS activity_uid
                FROM assignment a
                LEFT JOIN team t ON t.id = a.team_id
                LEFT JOIN org_unit o ON o.id = a.org_unit_id
                LEFT JOIN activity c ON c.id = a.activity_id
                WHERE a.id = :id""",
            new MapSqlParameterSource("id", id),
            (row, n) -> new CopiedPlacement(
                row.getString("team_uid"), row.getString("org_unit_uid"), row.getString("activity_uid"))));
    }

    /** Runs a locking read, and raises a wait past the bound as the lock failure it is. */
    private static <T> T bounded(Supplier<T> lockingRead) {
        try {
            return lockingRead.get();
        } catch (DataAccessException failure) {
            if (DatabaseFailures.sqlState(failure).filter(LOCK_NOT_AVAILABLE::equals).isPresent()) {
                throw new CannotAcquireLockException("Another change held the assignment past the lock's bound",
                    failure);
            }
            throw failure;
        }
    }

    private void bound() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("The assignment lock is taken inside a transaction: outside one it is let "
                + "go at once");
        }
        jdbc.queryForObject("SELECT set_config('lock_timeout', :timeout, true)",
            new MapSqlParameterSource("timeout", Math.max(1, timeout.toMillis()) + "ms"), String.class);
    }
}
