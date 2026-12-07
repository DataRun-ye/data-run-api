package org.nmcpye.datarun.jpa.datasubmission.revision;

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
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The journal's index on the stored assignment, its changeset on its own against PostgreSQL: it builds a valid index,
 * does nothing when run again, rolls back, fails after its lock timeout instead of waiting behind a writer, replaces an
 * invalid leftover, and only marks itself ran when a valid index is already there. With it, and with release E's index on
 * the schema-1 key, the assignment guard's statement ({@link SubmissionJournal#assignmentUsed}) reads one entry of
 * each index, used or not, and counts any accepted revision.
 */
class SubmissionRevisionAssignmentIndexMigrationIT {

    private static final String CHANGELOG =
        "config/liquibase/changelog/data_submission/20261206-submission-revision-assignment-index.xml";
    private static final String CHANGESET = "20261206-01-submission-revision-assignment-index";
    private static final String INDEX = "idx_submission_revision_assignment_uid";
    /** Revisions of the journal under test, and the assignments they are spread over. */
    private static final int REVISIONS = 20_000;
    private static final int ASSIGNMENTS = 5_000;

    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16.2");

    private static JdbcTemplate db;

    @BeforeAll
    static void startDatabase() {
        PG.start();
        db = new JdbcTemplate(new DriverManagerDataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword()));
        db.execute("CREATE TABLE assignment (id varchar(26) PRIMARY KEY, uid varchar(11) NOT NULL UNIQUE)");
        db.update("""
            INSERT INTO assignment (id, uid)
            SELECT 'A' || lpad(i::text, 25, '0'), 'a' || lpad(i::text, 10, '0') FROM generate_series(1, ?) AS i""",
            ASSIGNMENTS + 1);
        db.execute("CREATE SCHEMA journal");
        db.execute("""
            CREATE TABLE journal.submission_revision (
              submission_id varchar(26) NOT NULL,
              version bigint NOT NULL,
              form_data jsonb,
              metadata jsonb,
              item_type varchar(16) NOT NULL DEFAULT 'REVISION',
              payload jsonb,
              CONSTRAINT pk_submission_revision PRIMARY KEY (submission_id, version))""");
        // release E's index on the assignment a schema-1 item names (changeset 20261207-01)
        db.execute("""
            CREATE INDEX idx_submission_revision_payload_assignment
                ON journal.submission_revision ((payload ->> 'assignmentId'))""");
        // every assignment but the last has revisions; the first has one only at a submission's older version
        db.update("""
            INSERT INTO journal.submission_revision (submission_id, version, form_data, metadata)
            SELECT 'S' || lpad(i::text, 25, '0'), 0, '{}'::jsonb,
                   jsonb_build_object('assignment_uid', 'a' || lpad((2 + i % (? - 1))::text, 10, '0'),
                                      'note', repeat('x', 400))
            FROM generate_series(1, ?) AS i""", ASSIGNMENTS, REVISIONS);
        db.update("""
            INSERT INTO journal.submission_revision (submission_id, version, form_data, metadata)
            VALUES ('S0000000000000000000000001', -1, '{}'::jsonb, '{"assignment_uid": "a0000000001"}'::jsonb)""");
        db.execute("ANALYZE assignment");
    }

    @AfterAll
    static void stopDatabase() {
        PG.stop();
    }

    @BeforeEach
    void startFromNoIndexAndNoHistory() {
        db.execute("DROP INDEX IF EXISTS journal." + INDEX);
        db.execute("DROP TABLE IF EXISTS databasechangelog");
        db.execute("DROP TABLE IF EXISTS databasechangeloglock");
    }

    /**
     * One Liquibase run, as a fresh process would make it: within a process Liquibase keeps the history it read
     * and remembers a changelog it found up to date, even across a rollback.
     */
    private static void liquibase(boolean rollback) throws Exception {
        liquibase(rollback, null);
    }

    private static void liquibase(boolean rollback, String lockTimeout) throws Exception {
        ChangeLogHistoryServiceFactory.getInstance().resetAll();
        Scope.getCurrentScope().getSingleton(FastCheckService.class).clearCache();
        try (Connection connection = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())) {
            Database database = DatabaseFactory.getInstance()
                .findCorrectDatabaseImplementation(new JdbcConnection(connection));
            Liquibase liquibase = new Liquibase(CHANGELOG, new ClassLoaderResourceAccessor(), database);
            if (lockTimeout != null) {
                liquibase.setChangeLogParameter("submissionRevisionAssignmentIndexLockTimeout", lockTimeout);
            }
            if (rollback) {
                liquibase.rollback(1, (String) null);
            } else {
                liquibase.update(new Contexts(), new LabelExpression());
            }
        }
    }

    /** "valid", "invalid", or null when there is no such index. */
    private static String index() {
        List<Boolean> valid = db.queryForList("""
            SELECT i.indisvalid FROM pg_index i JOIN pg_class c ON c.oid = i.indexrelid
            JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = 'journal' AND c.relname = ?""", Boolean.class, INDEX);
        return valid.isEmpty() ? null : valid.get(0) ? "valid" : "invalid";
    }

    private static List<String> runs() {
        return db.queryForList("SELECT exectype FROM databasechangelog WHERE id = ?", String.class, CHANGESET);
    }

    @Test
    void itBuildsAValidExpressionIndexOnceAndRollsBack() throws Exception {
        liquibase(false);

        assertThat(index()).isEqualTo("valid");
        assertThat(db.queryForObject("SELECT pg_get_indexdef(?::regclass)", String.class, "journal." + INDEX))
            .contains("ON journal.submission_revision USING btree (((metadata ->> 'assignment_uid'::text)))");

        liquibase(false);
        assertThat(runs()).as("a second update runs nothing").containsExactly("EXECUTED");

        liquibase(true);
        assertThat(index()).isNull();
        assertThat(runs()).isEmpty();

        liquibase(false);
        assertThat(index()).isEqualTo("valid");
    }

    /** A writer's open transaction holds a lock the build needs: the migration fails visibly instead of waiting. */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void aHeldWriteLockMakesTheMigrationFailAfterItsLockTimeoutInsteadOfWaiting() throws Exception {
        try (Connection writer = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())) {
            writer.setAutoCommit(false);
            try (Statement statement = writer.createStatement()) {
                statement.execute("LOCK TABLE journal.submission_revision IN ROW EXCLUSIVE MODE");
            }
            long start = System.nanoTime();
            assertThatThrownBy(() -> liquibase(false, "2s")).hasStackTraceContaining("lock timeout");
            assertThat((System.nanoTime() - start) / 1e9).isBetween(1.5, 20.0);
            writer.rollback();
        }

        assertThat(index()).isNull();
        assertThat(runs()).isEmpty();
        liquibase(false);
        assertThat(index()).isEqualTo("valid");
    }

    /** An invalid leftover (an interrupted concurrent build) is not taken as done: it is dropped and built again. */
    @Test
    void anInvalidLeftoverIsDroppedAndTheIndexBuiltNormally() throws Exception {
        db.execute("CREATE INDEX " + INDEX + " ON journal.submission_revision (version)");
        db.update("UPDATE pg_index SET indisvalid = false WHERE indexrelid = ?::regclass", "journal." + INDEX);
        assertThat(index()).isEqualTo("invalid");

        liquibase(false);

        assertThat(index()).isEqualTo("valid");
        assertThat(db.queryForObject("SELECT pg_get_indexdef(?::regclass)", String.class, "journal." + INDEX))
            .contains("(metadata ->> 'assignment_uid'::text)");
        assertThat(runs()).containsExactly("EXECUTED");
    }

    /** Where an earlier build of it ran, the valid index exists and this changeset only marks itself ran. */
    @Test
    void itOnlyMarksItselfRanWhenAValidIndexIsAlreadyThere() throws Exception {
        db.execute("CREATE INDEX " + INDEX + " ON journal.submission_revision ((metadata ->> 'assignment_uid'))");

        liquibase(false);

        assertThat(index()).isEqualTo("valid");
        assertThat(runs()).containsExactly("MARK_RAN");
    }

    /**
     * The guard's statement, as the journal sends it: with the indexes it reads one entry of each, whether the
     * assignment was used or not, without statistics on the new expressions and with them; any item counts, an older
     * one included, a schema-1 one by the assignment's id, and one of another type, which a later image appends for
     * work done under the assignment; an assignment no item names, and an id that names no assignment, have none.
     */
    @Test
    void theGuardsStatementReadsTheIndexesAndCountsAnyItem() throws Exception {
        liquibase(false);
        SubmissionJournal journal = new SubmissionJournal(new NamedParameterJdbcTemplate(db));
        String olderOnly = "A0000000000000000000000001";
        String used = "A0000000000000000000000002";
        String unused = "A" + String.format("%025d", ASSIGNMENTS + 1);
        String bySchemaOne = "A" + String.format("%025d", ASSIGNMENTS + 2);
        String heldOnly = "A" + String.format("%025d", ASSIGNMENTS + 3);
        db.update("""
            INSERT INTO journal.submission_revision (submission_id, version, item_type, payload)
            VALUES ('S1000000000000000000000001', 0, 'REVISION', jsonb_build_object('assignmentId', ?::text)),
                   ('S1000000000000000000000002', 0, 'HOLD', jsonb_build_object('assignmentId', ?::text))""",
            bySchemaOne, heldOnly);

        try {
            assertThat(journal.assignmentUsed(used)).isTrue();
            assertThat(journal.assignmentUsed(olderOnly)).as("a revision older than its submission's head").isTrue();
            assertThat(journal.assignmentUsed(bySchemaOne)).as("a schema-1 revision, by the assignment's id").isTrue();
            assertThat(journal.assignmentUsed(heldOnly)).as("an item of another type: the safe answer").isTrue();
            assertThat(journal.assignmentUsed(unused)).isFalse();
            assertThat(journal.assignmentUsed("no such assignment")).isFalse();

            for (boolean analysed : List.of(false, true)) {
                if (analysed) {
                    db.execute("ANALYZE journal.submission_revision");
                }
                for (String assignment : List.of(used, unused)) {
                    String plan = String.join("\n", db.queryForList(
                        "EXPLAIN " + ItemReader.ASSIGNMENT_USED.replace(":assignmentId", "?"), String.class,
                        assignment, assignment));
                    assertThat(plan).as(assignment + (analysed ? ", analysed" : ""))
                        .contains("Index Scan using " + INDEX)
                        .contains("Index Scan using idx_submission_revision_payload_assignment")
                        .doesNotContain("Seq Scan on submission_revision");
                }
            }
        } finally {
            db.update("DELETE FROM journal.submission_revision WHERE submission_id LIKE 'S1%'");
        }
    }
}
