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
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Attribution;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Command;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The journal's position (changeset {@code 20261218-01}), against PostgreSQL migrated through the whole changelog:
 * items stored before it are numbered by (recorded_at, submission_id, version); every insert after it, this release's
 * and the rollback images', gets the next position under a lock held until its transaction ends, so concurrent
 * transactions become visible in position order and a reader taking every item after position N misses none, where a
 * reader going by recorded_at does.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SubmissionRevisionPositionMigrationIT {

    private static final String MASTER = "config/liquibase/master.xml";
    private static final String CHANGESET = "20261218-01-submission-revision-position";
    private static final long LOCK_KEY = 7670314525500899329L;

    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16.2");

    private static JdbcTemplate db;
    private static NamedParameterJdbcTemplate named;
    private static String actor;

    @BeforeAll
    static void migrate() throws Exception {
        PG.start();
        DriverManagerDataSource dataSource =
            new DriverManagerDataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
        db = new JdbcTemplate(dataSource);
        named = new NamedParameterJdbcTemplate(dataSource);
        liquibase(0);
        actor = ulid();
        named.update("""
                INSERT INTO app_user (id, uid, login, password_hash, activated, lang_key, created_by)
                VALUES (:id, :uid, :login, 'x', true, 'en', 'position-test')""",
            Map.of("id", actor, "uid", actor.substring(15), "login", "position-" + actor.toLowerCase()));
    }

    @AfterAll
    static void stopDatabase() {
        PG.stop();
    }

    /**
     * Items stored before the changeset, as the previous release left them, are numbered by when they were recorded,
     * then by submission and version: here out of their insertion order, with ties on the time. The sequence goes on
     * after them, and the journal's guard is as it was: the changeset's own UPDATE was the only one let through.
     */
    @Test
    @Order(1)
    void itemsStoredBeforeAreNumberedByRecordedAtSubmissionAndVersion() throws Exception {
        liquibase(1);
        assertThat(columns()).doesNotContain("position");
        String late = submission("01J0000000000000000000000B");
        String early = submission("01J0000000000000000000000C");
        String tied = submission("01J0000000000000000000000A");
        recordedAt(late, 0, null, "2026-12-10T10:00:00Z");
        recordedAt(early, 0, null, "2026-12-10T08:00:00Z");
        raiseVersion(early);
        recordedAt(early, 1, 0L, "2026-12-10T10:00:00Z");
        recordedAt(tied, 0, null, "2026-12-10T10:00:00Z");

        liquibase(0);

        assertThat(db.queryForList("""
                SELECT submission_id || ':' || version FROM journal.submission_revision
                WHERE submission_id IN (?, ?, ?) ORDER BY position""", String.class, late, early, tied))
            .containsExactly(early + ":0", tied + ":0", late + ":0", early + ":1");
        assertThat(db.queryForList("SELECT position FROM journal.submission_revision ORDER BY position", Long.class))
            .containsExactly(1L, 2L, 3L, 4L);
        assertThat(append(late, 1, 0L)).as("the next insert").isEqualTo(5L);
        assertThat(nullable()).isFalse();
        assertThat(db.queryForObject("""
                SELECT count(*) FROM pg_constraint
                WHERE conrelid = 'journal.submission_revision'::regclass AND conname = 'ux_submission_revision_position'
                  AND contype = 'u'""", Long.class)).isEqualTo(1L);
        assertThat(db.queryForObject("""
                SELECT prosrc FROM pg_proc WHERE oid = 'journal.submission_revision_refuse_change'::regproc""",
            String.class)).as("the guard as 20261124-c05 made it").doesNotContain("filled", "position");
        assertThatThrownBy(() -> db.update("UPDATE journal.submission_revision SET position = position + 100"))
            .hasMessageContaining("append-only");
        assertThatThrownBy(() -> db.update("""
                UPDATE journal.submission_revision SET reason = 'x' WHERE submission_id = ?""", late))
            .hasMessageContaining("append-only");
        assertThatThrownBy(() -> db.update("DELETE FROM journal.submission_revision WHERE submission_id = ?", late))
            .hasMessageContaining("append-only");
    }

    /**
     * Whoever inserts gets the next position: this release's writer, and the rollback image's insert, 6.5.11's, as
     * released, which names its columns and not the position; 6.5.10's too. A position an insert names is replaced.
     */
    @Test
    @Order(2)
    void everyInsertGetsTheNextPositionWhoeverInserts() {
        String id = submission(ulid());
        new RowChangeRecorder(named).record(id, 0, null, Command.UPLOAD, new Attribution(actor, null, null));
        long first = position(id, 0);
        raiseVersion(id);
        assertThat(named.update(ReleasedJournalInserts.APPEND_SQL_6_5_11, released(id, 1, 0L))).isEqualTo(1);
        raiseVersion(id);
        assertThat(named.update(ReleasedJournalInserts.APPEND_SQL, released(id, 2, 1L).addValue("kind", "UPDATE")))
            .isEqualTo(1);
        raiseVersion(id);
        db.update("""
            INSERT INTO journal.submission_revision (submission_id, version, previous_version, kind, command,
                                                     actor_user_id, metadata, position)
            VALUES (?, 3, 2, 'UPDATE', 'UPLOAD', ?, '{}'::jsonb, 1)""", id, actor);

        assertThat(List.of(position(id, 1), position(id, 2), position(id, 3)))
            .containsExactly(first + 1, first + 2, first + 3);
    }

    /**
     * The first transaction to insert holds the lock until it ends: a second one waits at its own insert, on the
     * advisory lock, and gets the next position only once the first has committed. So they commit in position order.
     */
    @Test
    @Order(3)
    void concurrentTransactionsCommitInPositionOrder() throws Exception {
        String a = submission(ulid());
        String b = submission(ulid());
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection first = connection(); Connection second = connection()) {
            int secondPid = pid(second);
            long firstPosition = insert(first, a, 0, null);
            Future<Long> waiting = pool.submit(() -> insert(second, b, 0, null));

            awaitAdvisoryWait(secondPid);
            assertThat(waiting).isNotDone();
            assertThat(visible(a)).as("the first, not yet committed").isFalse();
            first.commit();

            long secondPosition = waiting.get(10, TimeUnit.SECONDS);
            second.commit();
            assertThat(secondPosition).isGreaterThan(firstPosition);
            assertThat(visible(a)).isTrue();
            assertThat(visible(b)).isTrue();
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * Overlapping transactions: A starts first, B saves and commits, then A saves and commits. A reader going by
     * recorded_at, the transaction's start, passes A's time before A commits and never sees it; a reader taking every
     * item after the last position it saw finds it.
     */
    @Test
    @Order(4)
    void aReaderAfterPositionNMissesNothingWhereAReaderByTimeDoes() throws Exception {
        String a = submission(ulid());
        String b = submission(ulid());
        long cursor = maxPosition();
        try (Connection late = connection(); Connection early = connection()) {
            try (Statement start = early.createStatement()) {
                start.execute("SELECT now()");
            }
            Thread.sleep(20);
            insert(late, b, 0, null);
            late.commit();

            List<String> seenAfterPosition = after(cursor);
            assertThat(seenAfterPosition).containsExactly(b);
            cursor = maxPosition();
            String timeCursor = db.queryForObject(
                "SELECT recorded_at::text FROM journal.submission_revision WHERE submission_id = ?", String.class, b);

            insert(early, a, 0, null);
            early.commit();

            assertThat(after(cursor)).as("after the last position seen").containsExactly(a);
            assertThat(db.queryForList("""
                    SELECT submission_id FROM journal.submission_revision
                    WHERE recorded_at > ?::timestamptz AND submission_id IN (?, ?)""", String.class, timeCursor, a, b))
                .as("after the last time seen: A was recorded at its start, before B").isEmpty();
        }
    }

    /**
     * Writers in parallel, each holding its transaction open a few milliseconds after its insert, as an upload holds
     * it for its outbox row and its commit; a reader polling every item after the last position it saw. The reader
     * finds every item, each once.
     */
    @Test
    @Order(5)
    void aPollingReaderMissesNothingUnderConcurrentWriters() throws Exception {
        int writers = 8;
        int perWriter = 25;
        List<String> submissions = Collections.synchronizedList(new ArrayList<>());
        for (int i = 0; i < writers * perWriter; i++) {
            submissions.add(submission(ulid()));
        }
        long start = maxPosition();
        Set<Long> seen = ConcurrentHashMap.newKeySet();
        List<Long> duplicates = Collections.synchronizedList(new ArrayList<>());
        AtomicBoolean writing = new AtomicBoolean(true);
        CompletableFuture<Void> reader = CompletableFuture.runAsync(() -> {
            long cursor = start;
            while (true) {
                boolean last = !writing.get();
                for (long position : db.queryForList("""
                        SELECT position FROM journal.submission_revision WHERE position > ? ORDER BY position""",
                    Long.class, cursor)) {
                    if (!seen.add(position)) {
                        duplicates.add(position);
                    }
                    cursor = position;
                }
                if (last) {
                    return;
                }
            }
        });
        ExecutorService pool = Executors.newFixedThreadPool(writers);
        List<Future<?>> done = new ArrayList<>();
        for (int w = 0; w < writers; w++) {
            int from = w * perWriter;
            done.add(pool.submit(() -> {
                try (Connection connection = connection()) {
                    for (int i = from; i < from + perWriter; i++) {
                        insert(connection, submissions.get(i), 0, null);
                        try (Statement hold = connection.createStatement()) {
                            hold.execute("SELECT pg_sleep(" + ThreadLocalRandom.current().nextInt(0, 4) / 1000.0 + ")");
                        }
                        connection.commit();
                    }
                }
                return null;
            }));
        }
        for (Future<?> writer : done) {
            writer.get(2, TimeUnit.MINUTES);
        }
        pool.shutdown();
        writing.set(false);
        reader.get(1, TimeUnit.MINUTES);

        Set<Long> stored = new TreeSet<>(db.queryForList(
            "SELECT position FROM journal.submission_revision WHERE position > ?", Long.class, start));
        assertThat(stored).hasSize(writers * perWriter);
        assertThat(new TreeSet<>(seen)).isEqualTo(stored);
        assertThat(duplicates).isEmpty();
    }

    /** Liquibase rollback drops the position, its trigger, function, key and sequence; 6.5.11's insert still works. */
    @Test
    @Order(6)
    void theRollbackDropsThePositionAndTheReleasedInsertStillWorks() throws Exception {
        liquibase(1);

        assertThat(columns()).doesNotContain("position");
        assertThat(db.queryForObject("SELECT to_regclass('journal.submission_revision_position_seq')", String.class))
            .isNull();
        assertThat(db.queryForObject("""
                SELECT count(*) FROM pg_trigger WHERE tgname = 'submission_revision_position'""", Long.class))
            .isZero();
        String id = submission(ulid());
        assertThat(named.update(ReleasedJournalInserts.APPEND_SQL_6_5_11, released(id, 0, null))).isEqualTo(1);

        liquibase(0);
        assertThat(columns()).contains("position");
        assertThat(nullable()).isFalse();
    }

    // ---------------------------------------------------------------- fixture

    /** One Liquibase run of the whole changelog, as a fresh process makes it: an update, or a rollback of {@code n}. */
    private static void liquibase(int rollback) throws Exception {
        ChangeLogHistoryServiceFactory.getInstance().resetAll();
        Scope.getCurrentScope().getSingleton(FastCheckService.class).clearCache();
        try (Connection connection = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())) {
            Database database = DatabaseFactory.getInstance()
                .findCorrectDatabaseImplementation(new JdbcConnection(connection));
            Liquibase liquibase = new Liquibase(MASTER, new ClassLoaderResourceAccessor(), database);
            if (rollback > 0) {
                assertThat(db.queryForObject("""
                        SELECT id FROM databasechangelog ORDER BY orderexecuted DESC LIMIT 1""", String.class))
                    .as("the newest changeset is the one rolled back").isEqualTo(CHANGESET);
                liquibase.rollback(rollback, (String) null);
            } else {
                liquibase.update(new Contexts(), new LabelExpression());
            }
        }
    }

    private static Connection connection() throws SQLException {
        Connection connection = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
        connection.setAutoCommit(false);
        return connection;
    }

    /** This release's insert, in the connection's open transaction; returns the position it got. */
    private static long insert(Connection connection, String id, long version, Long previous) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("""
                INSERT INTO journal.submission_revision (submission_id, version, previous_version, kind, command,
                                                         actor_user_id, form_data, metadata)
                SELECT s.id, ?, ?, 'CREATE', 'UPLOAD', ?, s.form_data, journal.submission_revision_metadata(s)
                FROM data_submission s WHERE s.id = ?
                RETURNING position""")) {
            insert.setLong(1, version);
            insert.setObject(2, previous, Types.BIGINT);
            insert.setString(3, actor);
            insert.setString(4, id);
            try (ResultSet rs = insert.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static int pid(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT pg_backend_pid()")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    /** Waits until the backend waits on the journal's advisory lock. */
    private static void awaitAdvisoryWait(int pid) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < deadline) {
            Long waiting = db.queryForObject("""
                    SELECT count(*) FROM pg_locks
                    WHERE pid = ? AND locktype = 'advisory' AND NOT granted
                      AND ((classid::bigint << 32) | objid::bigint) = ?""", Long.class, pid, LOCK_KEY);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("The second insert never waited on the journal's lock");
    }

    private static boolean visible(String id) {
        return Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM journal.submission_revision WHERE submission_id = ?)", Boolean.class, id));
    }

    private static List<String> after(long position) {
        return db.queryForList(
            "SELECT submission_id FROM journal.submission_revision WHERE position > ? ORDER BY position",
            String.class, position);
    }

    private static long maxPosition() {
        Long max = db.queryForObject("SELECT coalesce(max(position), 0) FROM journal.submission_revision", Long.class);
        return max == null ? 0 : max;
    }

    private static long position(String id, long version) {
        Long position = db.queryForObject(
            "SELECT position FROM journal.submission_revision WHERE submission_id = ? AND version = ?", Long.class,
            id, version);
        return position == null ? -1 : position;
    }

    /** An item of the previous release, with the time it was recorded. */
    private static void recordedAt(String id, long version, Long previous, String recordedAt) {
        named.update("""
                INSERT INTO journal.submission_revision (submission_id, version, previous_version, kind, command,
                                                         actor_user_id, recorded_at, form_data, metadata)
                SELECT s.id, :version, :previous, CASE WHEN :version = 0 THEN 'CREATE' ELSE 'UPDATE' END, 'UPLOAD',
                       :actor, CAST(:recordedAt AS timestamptz), s.form_data, journal.submission_revision_metadata(s)
                FROM data_submission s WHERE s.id = :id""",
            new MapSqlParameterSource().addValue("id", id).addValue("version", version)
                .addValue("previous", previous, Types.BIGINT).addValue("actor", actor)
                .addValue("recordedAt", recordedAt));
    }

    /** 6.5.11's insert of the next item, as {@link RowChangeRecorder} makes it; returns its position. */
    private static long append(String id, long version, Long previous) {
        raiseVersion(id);
        assertThat(named.update(ReleasedJournalInserts.APPEND_SQL_6_5_11, released(id, version, previous)))
            .isEqualTo(1);
        return position(id, version);
    }

    private static MapSqlParameterSource released(String id, long version, Long previous) {
        return new MapSqlParameterSource()
            .addValue("submissionId", id)
            .addValue("version", version)
            .addValue("previousVersion", previous, Types.BIGINT)
            .addValue("command", "UPLOAD")
            .addValue("actorUserId", actor)
            .addValue("onBehalfOf", null, Types.VARCHAR)
            .addValue("reason", null, Types.VARCHAR);
    }

    private static List<String> columns() {
        return db.queryForList("""
            SELECT column_name FROM information_schema.columns
            WHERE table_schema = 'journal' AND table_name = 'submission_revision'""", String.class);
    }

    private static boolean nullable() {
        return "YES".equals(db.queryForObject("""
            SELECT is_nullable FROM information_schema.columns
            WHERE table_schema = 'journal' AND table_name = 'submission_revision' AND column_name = 'position'""",
            String.class));
    }

    /** A stored submission as JPA writes it, at version 0; returns its id. */
    private static String submission(String id) {
        named.update("""
                INSERT INTO data_submission (id, uid, template_uid, template_version_uid, template_version_no,
                                             assignment_uid, activity_uid, team_uid, org_unit_uid, status,
                                             form_data, lock_version, created_by, created_date, last_modified_by,
                                             last_modified_date, deleted)
                VALUES (:id, :uid, 'posForm0001', 'posVers0001', 1, 'posAssign01', 'posActiv001', 'posTeam0001',
                        'posOrgUn001', 'DONE', '{"main": {"name": "first"}}'::jsonb, 0, 'position-test',
                        TIMESTAMP '2026-12-01 08:00:00', 'position-test', TIMESTAMP '2026-12-01 08:00:00', false)""",
            new MapSqlParameterSource().addValue("id", id).addValue("uid", id.substring(15)));
        return id;
    }

    /** A change of the row as JPA flushes it: the version raised by one. */
    private static void raiseVersion(String id) {
        db.update("""
            UPDATE data_submission SET lock_version = lock_version + 1,
                                       form_data = jsonb_set(form_data, '{main,changed}', to_jsonb(lock_version + 1))
            WHERE id = ?""", id);
    }

    private static String ulid() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 26).toUpperCase();
    }
}
