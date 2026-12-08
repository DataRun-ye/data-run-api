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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Types;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The journal's items, expanded (changeset {@code 20261207-01}), against PostgreSQL migrated through the whole
 * changelog: the rollback image's inserts, as 6.5.10 released them, still succeed and are marked accepted revisions of
 * payload schema 0; a schema-1 item fits beside them in one version sequence; an old-shape item keeps its kind and its
 * metadata; and the changeset's own rollback restores today's table while every item is of schema 0, and refuses once
 * one is not.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SubmissionRevisionItemsMigrationIT {

    private static final String MASTER = "config/liquibase/master.xml";
    private static final String CHANGESET = "20261207-01-submission-revision-items";
    private static final String LEGACY_SHAPE = "ck_submission_revision_legacy_shape";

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
                VALUES (:id, :uid, :login, 'x', true, 'en', 'items-test')""",
            Map.of("id", actor, "uid", actor.substring(15), "login", "items-" + actor.toLowerCase()));
    }

    @AfterAll
    static void stopDatabase() {
        PG.stop();
    }

    @Test
    @Order(1)
    void sixFiveTensInsertSucceedsAndIsMarkedAnAcceptedRevisionOfSchemaZero() {
        String id = submission(0, false);
        assertThat(releasedAppend(id, 0, null, "CREATE", "UPLOAD")).isEqualTo(1);
        raiseVersion(id, true);
        assertThat(releasedAppend(id, 1, 0L, "DELETE", "UPLOAD")).isEqualTo(1);

        assertThat(db.queryForList("""
                SELECT version, kind, item_type, payload_schema::int AS payload_schema, payload IS NULL AS no_payload,
                       detail IS NULL AS no_detail, metadata ->> 'deleted' AS deleted
                FROM journal.submission_revision WHERE submission_id = ? ORDER BY version""", id))
            .containsExactly(
                Map.of("version", 0L, "kind", "CREATE", "item_type", "REVISION", "payload_schema", 0,
                    "no_payload", true, "no_detail", true, "deleted", "false"),
                Map.of("version", 1L, "kind", "DELETE", "item_type", "REVISION", "payload_schema", 0,
                    "no_payload", true, "no_detail", true, "deleted", "true"));
    }

    @Test
    @Order(2)
    void sixFiveTensGapRepairRecordsAGapOnTheExpandedTable() throws Exception {
        String id = submission(0, false);
        assertThat(releasedAppend(id, 0, null, "CREATE", "UPLOAD")).isEqualTo(1);
        raiseVersion(id, false);
        raiseVersion(id, false);
        // its cue: an outbox row without a version above the watermark, as a release without the journal leaves it
        db.update("""
            INSERT INTO outbox (submission_id, submission_serial_number, submission_uid, topic, payload, event_type,
                                status, attempt, created_at)
            SELECT id, serial_number, uid, template_version_uid, form_data, 'UPDATE', 'success', 0, localtimestamp
            FROM data_submission WHERE id = ?""", id);

        inOneTransaction(ReleasedJournalInserts.GAP_REPAIR);

        assertThat(db.queryForMap("""
                SELECT version, previous_version, kind, command, actor_system, item_type, payload_schema::int AS payload_schema
                FROM journal.submission_revision WHERE submission_id = ? ORDER BY version DESC LIMIT 1""", id))
            .containsEntry("version", 2L).containsEntry("previous_version", 0L).containsEntry("kind", "BASELINE")
            .containsEntry("command", "GAP_REPAIR").containsEntry("actor_system", "MIGRATION")
            .containsEntry("item_type", "REVISION").containsEntry("payload_schema", 0);
    }

    /**
     * R1 appends schema-1 items: no kind, no metadata, the state in the payload and the reason in the detail. On a
     * rollback from R1 to this release, a legacy writer appends after them, in the same version sequence: the no-gap
     * rule and the primary key ignore the shape. The other checks still hold on a schema-1 item.
     */
    @Test
    @Order(4)
    void aSchemaOneItemFitsInTheSameVersionSequenceAsLegacyOnes() {
        String id = submission(0, false);
        assertThat(releasedAppend(id, 0, null, "CREATE", "UPLOAD")).isEqualTo(1);
        raiseVersion(id, false);
        schemaOneItem(id, 1, 0L, actor);
        raiseVersion(id, false);
        assertThat(releasedAppend(id, 2, 1L, "UPDATE", "UPLOAD")).as("a legacy item after a schema-1 one").isEqualTo(1);

        assertThat(db.queryForList("""
                SELECT version, payload_schema FROM journal.submission_revision WHERE submission_id = ?
                ORDER BY version""", id))
            .extracting(row -> row.get("version") + ":" + row.get("payload_schema"))
            .containsExactly("0:0", "1:1", "2:0");
        assertThatThrownBy(() -> schemaOneItem(id, 4, 1L, actor)).as("the no-gap rule, after a legacy item")
            .hasMessageContaining("names previous version 1, but its head is 2");
        assertThatThrownBy(() -> schemaOneItem(id, 1, 2L, actor)).as("a version above the previous one, kind or not")
            .hasMessageContaining("ck_submission_revision_version");
        assertThatThrownBy(() -> schemaOneItem(id, 3, 2L, null)).as("still exactly one actor")
            .hasMessageContaining("ck_submission_revision_actor");
        assertThatThrownBy(() -> db.update("""
                INSERT INTO journal.submission_revision (submission_id, version, previous_version, kind, command,
                                                         actor_user_id, metadata)
                VALUES (?, 4, 2, 'UPDATE', 'UPLOAD', ?, '{}'::jsonb)""", id, actor))
            .as("a stored kind still takes only its own versions: an UPDATE is the head plus one")
            .hasMessageContaining("ck_submission_revision_version");
    }

    @Test
    @Order(3)
    void theRollbackRestoresTodaysTableWhileEveryItemIsOfSchemaZero() throws Exception {
        assertThat(schemaOneItems()).as("no schema-1 item yet").isEmpty();

        liquibase(changesetsSinceTheExpand());

        assertThat(columns()).doesNotContain("item_type", "payload_schema", "payload", "detail");
        assertThat(nullable("kind")).isFalse();
        assertThat(nullable("metadata")).isFalse();
        assertThat(db.queryForObject("SELECT to_regclass('journal.idx_submission_revision_payload_assignment')",
            String.class)).isNull();
        assertThat(hasConstraint(LEGACY_SHAPE)).as("NOT NULL in the shape check's place").isFalse();
        String id = submission(0, false);
        assertThatThrownBy(() -> db.update("""
                INSERT INTO journal.submission_revision (submission_id, version, command, actor_user_id, metadata)
                VALUES (?, 0, 'UPLOAD', ?, '{}'::jsonb)""", id, actor))
            .as("today's table refuses a revision without a kind").hasMessageContaining("kind");
        assertThat(releasedAppend(id, 0, null, "CREATE", "UPLOAD")).as("6.5.10's insert, as before").isEqualTo(1);

        liquibase(0);
        assertThat(columns()).contains("item_type", "payload_schema", "payload", "detail");
        assertThat(hasConstraint(LEGACY_SHAPE)).isTrue();
        assertThat(db.queryForObject("""
                SELECT count(*) FROM journal.submission_revision
                WHERE item_type <> 'REVISION' OR payload_schema <> 0""", Long.class))
            .as("the items written meanwhile, marked by the defaults").isZero();
    }

    @Test
    @Order(5)
    void theRollbackRefusesOnceASchemaOneItemExistsAndLeavesTheTableExpanded() throws Exception {
        String id = submission(0, false);
        assertThat(releasedAppend(id, 0, null, "CREATE", "UPLOAD")).isEqualTo(1);
        raiseVersion(id, false);
        schemaOneItem(id, 1, 0L, actor);
        int changes = changesetsSinceTheExpand();

        assertThatThrownBy(() -> liquibase(changes)).hasStackTraceContaining("today's shape cannot hold");

        assertThat(columns()).contains("item_type", "payload_schema", "payload", "detail");
        assertThat(nullable("kind")).isTrue();
        assertThat(schemaOneItems()).contains(id);
        assertThat(db.queryForObject("SELECT count(*) FROM databasechangelog WHERE id = ?", Long.class, CHANGESET))
            .isEqualTo(1L);
    }

    /**
     * The log's own rule in place of the NOT NULLs E drops: an item of payload schema 0 keeps its kind and its
     * metadata, which hold its state and which 6.5.10 reads; only a later schema leaves them out. On the table the
     * refused rollback left expanded.
     */
    @Test
    @Order(6)
    void anOldShapeItemKeepsItsKindAndItsMetadata() {
        String id = submission(0, false);

        assertThatThrownBy(() -> db.update("""
                INSERT INTO journal.submission_revision (submission_id, version, command, actor_user_id, metadata)
                VALUES (?, 0, 'UPLOAD', ?, '{}'::jsonb)""", id, actor))
            .as("a schema-0 item without a kind").hasMessageContaining(LEGACY_SHAPE);
        assertThatThrownBy(() -> db.update("""
                INSERT INTO journal.submission_revision (submission_id, version, kind, command, actor_user_id)
                VALUES (?, 0, 'CREATE', 'UPLOAD', ?)""", id, actor))
            .as("a schema-0 item without its metadata").hasMessageContaining(LEGACY_SHAPE);
        assertThatThrownBy(() -> db.update("""
                INSERT INTO journal.submission_revision (submission_id, version, command, actor_user_id, payload_schema,
                                                         payload)
                VALUES (?, 0, 'UPLOAD', ?, 0, '{}'::jsonb)""", id, actor))
            .as("a payload does not stand for them in schema 0").hasMessageContaining(LEGACY_SHAPE);
        assertThat(releasedAppend(id, 0, null, "CREATE", "UPLOAD")).as("6.5.10's insert names both").isEqualTo(1);
        raiseVersion(id, false);
        schemaOneItem(id, 1, 0L, actor);
        assertThat(db.queryForObject("""
                SELECT kind IS NULL AND metadata IS NULL FROM journal.submission_revision
                WHERE submission_id = ? AND version = 1""", Boolean.class, id))
            .as("a schema-1 item stores neither").isTrue();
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
                liquibase.rollback(rollback, (String) null);
            } else {
                liquibase.update(new Contexts(), new LabelExpression());
            }
        }
    }

    /** The statements in one transaction of their own, as a changeset runs them. */
    private static void inOneTransaction(List<String> statements) throws Exception {
        try (Connection connection = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                for (String sql : statements) {
                    statement.execute(sql);
                }
            }
            connection.commit();
        }
    }

    /** The changesets run since the expand, itself included: Liquibase rolls back the newest first. */
    private static int changesetsSinceTheExpand() {
        Integer n = db.queryForObject("""
            SELECT count(*) FROM databasechangelog
            WHERE orderexecuted >= (SELECT orderexecuted FROM databasechangelog WHERE id = ?)""", Integer.class,
            CHANGESET);
        return n == null ? 0 : n;
    }

    private static int releasedAppend(String id, long version, Long previous, String kind, String command) {
        return named.update(ReleasedJournalInserts.APPEND_SQL, new MapSqlParameterSource()
            .addValue("submissionId", id)
            .addValue("version", version)
            .addValue("previousVersion", previous, Types.BIGINT)
            .addValue("kind", kind)
            .addValue("command", command)
            .addValue("actorUserId", actor)
            .addValue("onBehalfOf", null, Types.VARCHAR)
            .addValue("reason", null, Types.VARCHAR));
    }

    private static void schemaOneItem(String id, long version, Long previous, String actorUserId) {
        named.update("""
                INSERT INTO journal.submission_revision (submission_id, version, previous_version, item_type, command,
                                                         actor_user_id, payload_schema, payload, detail)
                VALUES (:id, :version, :previous, 'REVISION', 'UPLOAD', :actor, 1,
                        '{"formVersionId": "v1", "subject": {"type": "ORG_UNIT", "id": "o1"}, "activityId": "c1",
                          "assignmentId": "a1", "progressStatus": null, "deleted": false,
                          "entered": {"start": null, "end": null}, "document": {"main": {"x": 1}}}'::jsonb,
                        '{}'::jsonb)""",
            new MapSqlParameterSource().addValue("id", id).addValue("version", version)
                .addValue("previous", previous, Types.BIGINT).addValue("actor", actorUserId, Types.VARCHAR));
    }

    private static List<String> schemaOneItems() {
        return db.queryForList("SELECT submission_id FROM journal.submission_revision WHERE payload_schema <> 0",
            String.class);
    }

    private static List<String> columns() {
        return db.queryForList("""
            SELECT column_name FROM information_schema.columns
            WHERE table_schema = 'journal' AND table_name = 'submission_revision'""", String.class);
    }

    private static boolean hasConstraint(String name) {
        return Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM pg_constraint
                           WHERE conrelid = 'journal.submission_revision'::regclass AND conname = ?)""",
            Boolean.class, name));
    }

    private static boolean nullable(String column) {
        return "YES".equals(db.queryForObject("""
            SELECT is_nullable FROM information_schema.columns
            WHERE table_schema = 'journal' AND table_name = 'submission_revision' AND column_name = ?""",
            String.class, column));
    }

    /** A stored submission as JPA writes it, with a fresh id; returns the id. */
    private static String submission(long lockVersion, boolean deleted) {
        String id = ulid();
        named.update("""
                INSERT INTO data_submission (id, uid, template_uid, template_version_uid, template_version_no,
                                             assignment_uid, activity_uid, team_uid, org_unit_uid, status,
                                             form_data, lock_version, created_by, created_date, last_modified_by,
                                             last_modified_date, deleted)
                VALUES (:id, :uid, 'itmForm0001', 'itmVers0001', 1, 'itmAssign01', 'itmActiv001', 'itmTeam0001',
                        'itmOrgUn001', 'DONE', '{"main": {"name": "first"}}'::jsonb, :lockVersion, 'items-test',
                        TIMESTAMP '2026-12-01 08:00:00', 'items-test', TIMESTAMP '2026-12-01 08:00:00', :deleted)""",
            new MapSqlParameterSource().addValue("id", id).addValue("uid", id.substring(15))
                .addValue("lockVersion", lockVersion).addValue("deleted", deleted));
        return id;
    }

    /** A change of the row as JPA flushes it: the version raised by one. */
    private static void raiseVersion(String id, boolean deleted) {
        db.update("""
            UPDATE data_submission SET lock_version = lock_version + 1, deleted = ?,
                                       form_data = jsonb_set(form_data, '{main,changed}', to_jsonb(lock_version + 1))
            WHERE id = ?""", deleted, id);
    }

    private static String ulid() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 26).toUpperCase();
    }
}
