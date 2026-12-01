package org.nmcpye.datarun.jpa.datasubmission.conflict;

import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.Scope;
import liquibase.changelog.ChangeLogHistoryServiceFactory;
import liquibase.changelog.FastCheckService;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The changeset of the conflict's third cause, against PostgreSQL, after the conflict table's own changeset, with the
 * two tables that one references reduced to their keys: it widens the cause check by {@code SUBMISSION_DELETED} and
 * nothing else, runs once, rolls back to the check as it was while no conflict records that cause, and refuses to roll
 * back once one does.
 */
@Timeout(60)
class ConflictCauseMigrationIT {

    private static final String TABLE_CHANGELOG =
        "config/liquibase/changelog/submission_review/20261125-submission-review-conflict.xml";
    private static final String CAUSE_CHANGELOG =
        "config/liquibase/changelog/submission_review/20261127-conflict-cause-submission-deleted.xml";
    private static final String CHANGESET = "20261127-s2-03-conflict-cause-submission-deleted";

    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16.2");

    private static JdbcTemplate db;

    @BeforeAll
    static void startDatabase() {
        PG.start();
        db = new JdbcTemplate(new DriverManagerDataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword()));
    }

    @AfterAll
    static void stopDatabase() {
        PG.stop();
    }

    @BeforeEach
    void startFromTheConflictTable() throws Exception {
        db.execute("DROP SCHEMA IF EXISTS submission_review CASCADE");
        db.execute("DROP TABLE IF EXISTS databasechangelog");
        db.execute("DROP TABLE IF EXISTS databasechangeloglock");
        db.execute("DROP TABLE IF EXISTS data_submission");
        db.execute("DROP TABLE IF EXISTS app_user");
        db.execute("CREATE TABLE data_submission (id varchar(26) PRIMARY KEY)");
        db.execute("CREATE TABLE app_user (id varchar(26) PRIMARY KEY)");
        db.execute("INSERT INTO data_submission VALUES ('S1'), ('S2')");
        db.execute("INSERT INTO app_user VALUES ('U1'), ('U2')");
        liquibase(TABLE_CHANGELOG, false);
    }

    /** One Liquibase run of one changelog, as a fresh process would make it. */
    private static void liquibase(String changelog, boolean rollback) throws Exception {
        ChangeLogHistoryServiceFactory.getInstance().resetAll();
        Scope.getCurrentScope().getSingleton(FastCheckService.class).clearCache();
        try (Connection connection = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())) {
            Database database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            Liquibase liquibase = new Liquibase(changelog, new ClassLoaderResourceAccessor(), database);
            if (rollback) {
                liquibase.rollback(1, (String) null);
            } else {
                liquibase.update(new Contexts(), new LabelExpression());
            }
        }
    }

    private static List<String> runs() {
        return db.queryForList("SELECT exectype FROM databasechangelog WHERE id = ?", String.class, CHANGESET);
    }

    private static String causeCheck() {
        return db.queryForObject("""
            SELECT pg_get_constraintdef(oid) FROM pg_constraint
            WHERE conname = 'ck_conflict_cause' AND conrelid = 'submission_review.conflict'::regclass""", String.class);
    }

    /** An OPEN conflict of the given submission and uploader with the given cause and base. */
    private static void open(String submission, String uploader, String cause, String base) {
        db.update("""
            INSERT INTO submission_review.conflict (id, submission_id, uploader_user_id, state, cause, base_version,
                                                    rows_lack_ids, upload_route, phone_copy, first_received_at,
                                                    last_received_at)
            VALUES (gen_random_uuid()::text, ?, ?, 'OPEN', ?, %s, false, 'VERSIONED', '{}', now(), now())"""
            .formatted(base), submission, uploader, cause);
    }

    @Test
    void itWidensTheCauseCheckOnceAndRollsBackWhileNoConflictRecordsTheNewCause() throws Exception {
        assertThatThrownBy(() -> open("S1", "U1", "SUBMISSION_DELETED", "2"))
            .as("before the changeset").hasStackTraceContaining("ck_conflict_cause");

        liquibase(CAUSE_CHANGELOG, false);

        assertThat(causeCheck()).contains("'SERVER_SIDE_CHANGE'", "'SUBMISSION_DELETED'", "'DETECTION_ERROR'");
        open("S1", "U1", "SUBMISSION_DELETED", "2");
        open("S1", "U2", "SERVER_SIDE_CHANGE", "0");
        open("S2", "U1", "DETECTION_ERROR", "NULL");
        assertThatThrownBy(() -> open("S2", "U2", "CHANGED", "0")).hasStackTraceContaining("ck_conflict_cause");
        assertThatThrownBy(() -> open("S2", "U2", "SUBMISSION_DELETED", "NULL"))
            .as("detection knows the base of a deleted submission's copy").hasStackTraceContaining("ck_conflict_base");

        liquibase(CAUSE_CHANGELOG, false);
        assertThat(runs()).as("a second update runs nothing").containsExactly("EXECUTED");

        db.update("DELETE FROM submission_review.conflict WHERE cause = 'SUBMISSION_DELETED'");
        liquibase(CAUSE_CHANGELOG, true);

        assertThat(runs()).isEmpty();
        assertThat(causeCheck()).contains("'SERVER_SIDE_CHANGE'", "'DETECTION_ERROR'").doesNotContain("SUBMISSION_DELETED");
        assertThatThrownBy(() -> open("S1", "U1", "SUBMISSION_DELETED", "2")).hasStackTraceContaining("ck_conflict_cause");
        assertThat(db.queryForObject("SELECT count(*) FROM submission_review.conflict", Integer.class))
            .as("the other causes' conflicts stay").isEqualTo(2);
    }

    /** Rewriting the cause as SERVER_SIDE_CHANGE would record a change that did not happen: the rollback refuses. */
    @Test
    void theRollbackRefusesOnceAConflictRecordsTheNewCause() throws Exception {
        liquibase(CAUSE_CHANGELOG, false);
        open("S1", "U1", "SUBMISSION_DELETED", "2");

        assertThatThrownBy(() -> liquibase(CAUSE_CHANGELOG, true)).hasStackTraceContaining("never roll it back");

        assertThat(runs()).containsExactly("EXECUTED");
        assertThat(causeCheck()).contains("'SUBMISSION_DELETED'");
        assertThat(db.queryForObject("SELECT cause FROM submission_review.conflict", String.class))
            .isEqualTo("SUBMISSION_DELETED");
    }
}
