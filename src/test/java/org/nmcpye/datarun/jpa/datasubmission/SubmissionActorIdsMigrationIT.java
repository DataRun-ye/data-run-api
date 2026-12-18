package org.nmcpye.datarun.jpa.datasubmission;

import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.Scope;
import liquibase.changelog.ChangeLogHistoryServiceFactory;
import liquibase.changelog.ChangeSet;
import liquibase.changelog.FastCheckService;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The actor-id changesets against PostgreSQL, as production meets them: a fresh database is migrated up to just before
 * the first of them, given users, submissions with their revisions and outbox rows, and held uploads the way the
 * application leaves them, then migrated the rest of the way. The tests read which user each submission is credited to
 * (the uploader its journal's CREATE revision names, else its stored login's user) and which user each held upload's
 * logins resolved to, and compare every table, the new columns left out, before and after: the backfill changes nothing
 * else and writes no change row.
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class SubmissionActorIdsMigrationIT {

    private static final String MASTER = "config/liquibase/master.xml";
    /** The first actor-id changeset: the first phase stops just before it. */
    static final String FIRST = "20261201-01-submission-created-by-user-id";
    static final String HELD = "20261201-02-held-submission-user-ids";
    /**
     * The columns the changesets add, left out when tables are compared; the journal's are release E's expand and the
     * position (20261218-01).
     */
    private static final Map<String, List<String>> NEW_COLUMNS = Map.of(
        "public.data_submission", List.of("created_by_user_id"),
        "public.held_submission", List.of("submitted_by_user_id", "decided_by_user_id"),
        "journal.submission_revision", List.of("item_type", "payload_schema", "payload", "detail", "position"));
    /**
     * Not compared: Liquibase's own tables, and the gap repair's watermark, which that changeset moved to the newest
     * outbox row at every start until release E removed it.
     */
    private static final List<String> NOT_COMPARED = List.of(
        "public.databasechangelog", "public.databasechangeloglock", "journal.outbox_watermark");

    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16.2");

    private static JdbcTemplate db;
    private static NamedParameterJdbcTemplate named;

    private static String fieldOne;
    private static String capitalised;
    private static String twinLower;
    private static String twinUpper;
    private static String admin;
    /** Renamed after their upload: the stored login is the one they had then. */
    private static String renamedCreator;
    /** Uploaded under a login they gave up; {@link #newHolder} has it now. */
    private static String formerHolder;
    private static String newHolder;

    private static String exact;
    private static String caseOnly;
    private static String exactAmongTwins;
    private static String ambiguous;
    private static String noUser;
    private static String released;
    private static String renamedBeforeDeploy;
    private static String reusedLogin;
    private static String splitOff;
    private static List<String> seeded;

    private static String heldExact;
    private static String heldDecided;
    private static String heldUnknown;
    private static Map<String, String> before;
    private static Map<String, String> after;

    @BeforeAll
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    static void migrateAroundTheActorIds() throws Exception {
        PG.start();
        DriverManagerDataSource dataSource =
            new DriverManagerDataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
        db = new JdbcTemplate(dataSource);
        named = new NamedParameterJdbcTemplate(dataSource);
        migrate(true);
        assertThat(column("data_submission", "created_by_user_id")).as("the first phase stops before them").isEmpty();

        fieldOne = user("field-one");
        capitalised = user("Field-Two");
        twinLower = user("twin");
        twinUpper = user("TWIN");
        admin = user("an-admin");
        renamedCreator = user("renamed-since");
        formerHolder = user("gave-up-a-login");
        newHolder = user("reused-login");

        exact = submission("field-one", 0, false);
        revision(exact, 0, null, "CREATE", "UPLOAD", fieldOne, null, null);
        outbox(exact, 0, "SAVE");

        caseOnly = submission("FIELD-TWO", 2, false);
        revision(caseOnly, 2, null, "BASELINE", "MIGRATION", null, "MIGRATION", null);

        exactAmongTwins = submission("TWIN", 0, false);
        revision(exactAmongTwins, 0, null, "CREATE", "LEGACY_UPLOAD", twinUpper, null, null);
        outbox(exactAmongTwins, 0, "SAVE");

        ambiguous = submission("Twin", 1, true);
        revision(ambiguous, 1, null, "BASELINE", "MIGRATION", null, "MIGRATION", null);

        noUser = submission("collector-before-datarun", 3, false);
        revision(noUser, 3, null, "BASELINE", "MIGRATION", null, "MIGRATION", null);

        released = submission("field-one", 0, false);
        revision(released, 0, null, "CREATE", "HELD_RELEASE", admin, null, fieldOne);
        outbox(released, 0, "SAVE");

        renamedBeforeDeploy = submission("login-before-rename", 0, false);
        revision(renamedBeforeDeploy, 0, null, "CREATE", "UPLOAD", renamedCreator, null, null);
        outbox(renamedBeforeDeploy, 0, "SAVE");

        reusedLogin = submission("reused-login", 0, false);
        revision(reusedLogin, 0, null, "CREATE", "LEGACY_UPLOAD", formerHolder, null, null);
        outbox(reusedLogin, 0, "SAVE");

        // A split-off keeps its source's creator login; its CREATE revision names the reviewer who split it.
        splitOff = submission("field-one", 0, false);
        revision(splitOff, 0, null, "CREATE", "SPLIT", admin, null, null);
        outbox(splitOff, 0, "SAVE");

        seeded = List.of(exact, caseOnly, exactAmongTwins, ambiguous, noUser, released, renamedBeforeDeploy, reusedLogin,
            splitOff);

        heldExact = held("field-one", "HELD", null);
        heldDecided = held("FIELD-TWO", "RELEASED", "an-admin");
        heldUnknown = held("collector-before-datarun", "DISCARDED", "Twin");
        before = contents();

        migrate(false);
        after = contents();
    }

    @AfterAll
    static void stopDatabase() {
        PG.stop();
    }

    // ---------------------------------------------------------------- data_submission.created_by_user_id

    @Test
    void eachCreatorIsTheJournalsUploaderElseTheExactLoginElseTheOneCaseInsensitiveMatchElseNull() {
        assertThat(creators()).containsExactlyInAnyOrderEntriesOf(Map.of(
            exact, fieldOne,
            caseOnly, capitalised,
            exactAmongTwins, twinUpper,
            ambiguous, "NULL: two users match it ignoring case",
            noUser, "NULL: no user has the login",
            released, fieldOne,
            renamedBeforeDeploy, renamedCreator,
            reusedLogin, formerHolder,
            splitOff, fieldOne));
    }

    /**
     * Where the journal's CREATE revision names the uploader, the creator is that user: for a release the uploader it
     * acts for, not the admin.
     */
    @Test
    void theBackfillAgreesWithTheJournalWhereTheJournalNamesTheUploader() {
        List<String> disagreeing = named.queryForList("""
            SELECT s.id FROM data_submission s
            JOIN journal.submission_revision r ON r.submission_id = s.id AND r.kind = 'CREATE'
            WHERE s.id IN (:ids)
              AND r.command IN ('UPLOAD', 'LEGACY_UPLOAD', 'HELD_RELEASE', 'CONFLICT_ACCEPT')
              AND s.created_by_user_id IS DISTINCT FROM coalesce(r.on_behalf_of_user_id, r.actor_user_id)""",
            Map.of("ids", seeded), String.class);
        assertThat(disagreeing).isEmpty();
    }

    /** Renamed before the deploy: the stored login names no one now, and the journal still names the creator. */
    @Test
    void aCreatorRenamedBeforeTheDeployIsFilledFromTheJournal() {
        assertThat(count("SELECT count(*) FROM app_user WHERE lower(login) = 'login-before-rename'", Map.of()))
            .as("no user has the stored login now").isZero();
        assertThat(creatorLogin(renamedBeforeDeploy)).as("the creator, by their login now").isEqualTo("renamed-since");
        assertThat(creators()).containsEntry(renamedBeforeDeploy, renamedCreator);
    }

    /** The stored login is someone else's now: the journal names the creator, and the login's new holder is not it. */
    @Test
    void aLoginNowHeldBySomeoneElseIsNeverCreditedWhenTheJournalNamesTheCreator() {
        assertThat(db.queryForObject("SELECT id FROM app_user WHERE login = 'reused-login'", String.class))
            .as("the stored login names another user now").isEqualTo(newHolder);
        assertThat(creatorLogin(reusedLogin)).as("the creator, by their login now").isEqualTo("gave-up-a-login");
        assertThat(creators()).containsEntry(reusedLogin, formerHolder);
        assertThat(count("SELECT count(*) FROM data_submission WHERE created_by_user_id = :id", Map.of("id", newHolder)))
            .as("the login's new holder is credited with nothing").isZero();
    }

    /**
     * A CREATE revision of a command that does not create for an uploader (a split-off's names the reviewer) is not
     * read as the creator: the stored login is.
     */
    @Test
    void aCreateThatNamesNoUploaderLeavesTheCreatorToTheLogin() {
        assertThat(creatorLogin(splitOff)).as("the creator, by their login now").isEqualTo("field-one");
        assertThat(creators()).containsEntry(splitOff, fieldOne);
        assertThat(count("SELECT count(*) FROM data_submission WHERE created_by_user_id = :id", Map.of("id", admin)))
            .as("the reviewer who split it is credited with nothing").isZero();
    }

    @Test
    void theBackfillChangesNothingElseAndWritesNoChangeRow() {
        assertThat(after).as("every table, the new columns left out").isEqualTo(before);
        assertThat(after.get("journal.submission_revision")).startsWith("9 ");
        assertThat(after.get("public.outbox")).startsWith("6 ");
        assertThat(count("""
            SELECT count(*) FROM data_submission s
            WHERE s.id IN (:ids)
              AND journal.submission_revision_metadata(s) IS DISTINCT FROM (
                  SELECT r.metadata FROM journal.submission_revision r WHERE r.submission_id = s.id
                  ORDER BY r.version DESC LIMIT 1)""", Map.of("ids", seeded)))
            .as("each head revision still records its row").isZero();
    }

    /** The backfill is plain SQL: no trigger or rule on the tables it writes could write anything else. */
    @Test
    void theOnlyTriggersAreTheJournals() {
        assertThat(db.queryForList("""
            SELECT n.nspname || '.' || c.relname || ' ' || t.tgname
            FROM pg_trigger t JOIN pg_class c ON c.oid = t.tgrelid JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE NOT t.tgisinternal ORDER BY 1""", String.class))
            .containsExactly(
                "journal.submission_revision submission_revision_append_only",
                "journal.submission_revision submission_revision_no_gap",
                "journal.submission_revision submission_revision_no_truncate",
                "journal.submission_revision submission_revision_position");
        assertThat(count("SELECT count(*) FROM pg_rules WHERE schemaname NOT IN ('pg_catalog')", Map.of())).isZero();
        assertThat(count("SELECT count(*) FROM pg_event_trigger", Map.of())).isZero();
    }

    @Test
    void theCreatorIsAKeyToAppUser() {
        assertThat(column("data_submission", "created_by_user_id")).containsExactly("character varying 26 YES");
        assertThat(db.queryForObject("""
                SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'fk_data_submission_created_by_user'""",
            String.class)).isEqualTo("FOREIGN KEY (created_by_user_id) REFERENCES app_user(id)");
        assertThat(db.queryForObject("SELECT col_description('data_submission'::regclass, "
            + "(SELECT attnum FROM pg_attribute WHERE attrelid = 'data_submission'::regclass "
            + "AND attname = 'created_by_user_id'))", String.class)).contains("held release");
        assertThatThrownBy(() -> db.update("UPDATE data_submission SET created_by_user_id = 'NO-SUCH-USER' WHERE id = ?",
            noUser)).hasStackTraceContaining("fk_data_submission_created_by_user");
    }

    /**
     * Run again, the changesets do nothing. Rolled back, with the gap repair that ran after them, the columns go and
     * everything else stays; the next start adds and fills them again, with the same ids.
     */
    @Test
    void theyRunOnceRollBackToEverythingElseAndRunAgain() throws Exception {
        migrate(false);
        assertThat(db.queryForList("SELECT id FROM databasechangelog WHERE id LIKE '20261201-0%' ORDER BY id",
            String.class)).as("each ran once").containsExactly(FIRST, HELD);

        int sinceFirst = (int) count("""
            SELECT count(*) FROM databasechangelog
            WHERE orderexecuted >= (SELECT orderexecuted FROM databasechangelog WHERE id = :id)""",
            Map.of("id", FIRST));
        rollback(sinceFirst);
        assertThat(column("data_submission", "created_by_user_id")).isEmpty();
        assertThat(column("held_submission", "submitted_by_user_id")).isEmpty();
        assertThat(column("held_submission", "decided_by_user_id")).isEmpty();
        assertThat(contents()).as("everything else as it was").isEqualTo(before);

        migrate(false);
        assertThat(contents()).isEqualTo(after);
        assertThat(creators()).containsEntry(exact, fieldOne).containsEntry(released, fieldOne)
            .containsEntry(caseOnly, capitalised).containsEntry(renamedBeforeDeploy, renamedCreator)
            .containsEntry(reusedLogin, formerHolder);
        assertThat(heldUsers()).containsEntry(heldDecided, capitalised + " " + admin);
    }

    // ---------------------------------------------------------------- held_submission's user ids

    @Test
    void aHeldUploadsUsersResolveAsTheCreatorDoes() {
        assertThat(heldUsers()).containsExactlyInAnyOrderEntriesOf(Map.of(
            heldExact, fieldOne + " -",
            heldDecided, capitalised + " " + admin,
            heldUnknown, "- -"));
    }

    @Test
    void theHeldUsersAreKeysToAppUser() {
        assertThat(column("held_submission", "submitted_by_user_id")).containsExactly("character varying 26 YES");
        assertThat(column("held_submission", "decided_by_user_id")).containsExactly("character varying 26 YES");
        assertThat(db.queryForList("""
                SELECT pg_get_constraintdef(oid) FROM pg_constraint
                WHERE conname IN ('fk_held_submission_submitted_by_user', 'fk_held_submission_decided_by_user')
                ORDER BY conname""", String.class))
            .containsExactly("FOREIGN KEY (decided_by_user_id) REFERENCES app_user(id)",
                "FOREIGN KEY (submitted_by_user_id) REFERENCES app_user(id)");
        assertThatThrownBy(() -> db.update("UPDATE held_submission SET decided_by_user_id = 'NO-SUCH-USER' WHERE uid = ?",
            heldUnknown)).hasStackTraceContaining("fk_held_submission_decided_by_user");
    }

    // ---------------------------------------------------------------- helpers

    /** The login, now, of the user the submission is credited to; null when it is credited to no one. */
    private static String creatorLogin(String submissionId) {
        return db.queryForObject("""
            SELECT u.login FROM data_submission s LEFT JOIN app_user u ON u.id = s.created_by_user_id WHERE s.id = ?""",
            String.class, submissionId);
    }

    /** Each seeded held upload's uploader and decider ids, '-' for none. */
    private static Map<String, String> heldUsers() {
        Map<String, String> users = new TreeMap<>();
        named.queryForList("SELECT uid, submitted_by_user_id, decided_by_user_id FROM held_submission WHERE uid IN (:uids)",
            Map.of("uids", List.of(heldExact, heldDecided, heldUnknown))).forEach(row -> users.put(
            (String) row.get("uid"), (row.get("submitted_by_user_id") == null ? "-" : row.get("submitted_by_user_id"))
                + " " + (row.get("decided_by_user_id") == null ? "-" : row.get("decided_by_user_id"))));
        return users;
    }

    /** Each seeded submission's creator id, or why there is none. */
    private static Map<String, String> creators() {
        Map<String, String> creators = new TreeMap<>();
        named.queryForList("SELECT id, created_by_user_id FROM data_submission WHERE id IN (:ids)",
            Map.of("ids", seeded)).forEach(row -> creators.put((String) row.get("id"),
            row.get("created_by_user_id") == null ? null : (String) row.get("created_by_user_id")));
        creators.replace(ambiguous, null, "NULL: two users match it ignoring case");
        creators.replace(noUser, null, "NULL: no user has the login");
        return creators;
    }

    /**
     * Every table's row count and a digest of its rows, by schema-qualified name: a row is its JSON, without the
     * columns the actor-id changesets add.
     */
    static Map<String, String> contents() {
        Map<String, String> contents = new TreeMap<>();
        for (String table : db.queryForList("""
            SELECT format('%I.%I', table_schema, table_name) FROM information_schema.tables
            WHERE table_type = 'BASE TABLE' AND table_schema NOT IN ('pg_catalog', 'information_schema')
            ORDER BY 1""", String.class)) {
            if (NOT_COMPARED.contains(table)) {
                continue;
            }
            StringBuilder row = new StringBuilder("to_jsonb(t)");
            NEW_COLUMNS.getOrDefault(table, List.of()).forEach(column -> row.append(" - '").append(column).append('\''));
            contents.put(table, db.queryForObject("SELECT count(*) || ' ' || coalesce(md5(string_agg((" + row
                + ")::text, '|' ORDER BY (" + row + ")::text)), '-') FROM " + table + " t", String.class));
        }
        return contents;
    }

    /** The column's type, length and nullability, if it exists. */
    static List<String> column(String table, String column) {
        return db.queryForList("""
            SELECT data_type || ' ' || character_maximum_length || ' ' || is_nullable
            FROM information_schema.columns
            WHERE table_schema = 'public' AND table_name = ? AND column_name = ?""", String.class, table, column);
    }

    static long count(String sql, Map<String, ?> params) {
        Long n = named.queryForObject(sql, params, Long.class);
        return n == null ? 0 : n;
    }

    /**
     * One Liquibase run of the whole changelog, as a fresh process makes it. With {@code beforeFirst}, only the
     * changesets that come before the first actor-id changeset.
     */
    static void migrate(boolean beforeFirst) throws Exception {
        ChangeLogHistoryServiceFactory.getInstance().resetAll();
        Scope.getCurrentScope().getSingleton(FastCheckService.class).clearCache();
        try (Connection connection = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())) {
            Database database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            Liquibase liquibase = new Liquibase(MASTER, new ClassLoaderResourceAccessor(), database);
            if (beforeFirst) {
                List<ChangeSet> unrun = liquibase.listUnrunChangeSets(new Contexts(), new LabelExpression());
                int first = 0;
                while (first < unrun.size() && !unrun.get(first).getId().equals(FIRST)) {
                    first++;
                }
                assertThat(first).as("the actor-id changesets are in the changelog").isLessThan(unrun.size());
                liquibase.update(first, new Contexts(), new LabelExpression());
            } else {
                liquibase.update(new Contexts(), new LabelExpression());
            }
        }
    }

    /** One Liquibase rollback of the last {@code changes} changesets run, as a fresh process makes it. */
    static void rollback(int changes) throws Exception {
        ChangeLogHistoryServiceFactory.getInstance().resetAll();
        Scope.getCurrentScope().getSingleton(FastCheckService.class).clearCache();
        try (Connection connection = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())) {
            Database database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            new Liquibase(MASTER, new ClassLoaderResourceAccessor(), database).rollback(changes, (String) null);
        }
    }

    /** A user who can act, with a fresh id and the given login; returns the id. */
    static String user(String login) {
        String id = ulid();
        named.update("""
                INSERT INTO app_user (id, uid, login, password_hash, activated, lang_key, created_by)
                VALUES (:id, :uid, :login, 'x', true, 'en', 'ids-test')""",
            Map.of("id", id, "uid", id.substring(15), "login", login));
        return id;
    }

    /** A stored submission, as JPA writes it (UTC times), with a fresh id and the given creator login. */
    static String submission(String createdBy, long lockVersion, boolean deleted) {
        String id = ulid();
        named.update("""
                INSERT INTO data_submission (id, uid, template_uid, template_version_uid, template_version_no,
                                             assignment_uid, activity_uid, team_uid, team_code, org_unit_uid,
                                             org_unit_code, org_unit_name, status, start_entry_time,
                                             finished_entry_time, form_data, lock_version, created_by, created_date,
                                             last_modified_by, last_modified_date, deleted, deleted_at)
                VALUES (:id, :uid, 'idsForm0001', 'idsVers0001', 2, 'idsAssign01', 'idsActiv001', 'idsTeam0001',
                        'T1', 'idsOrgUn001', 'OU1', 'a village', 'COMPLETED',
                        TIMESTAMP '2026-11-20 05:00:00.25', TIMESTAMP '2026-11-20 05:10:00',
                        CAST('{"main": {"name": "first"}}' AS jsonb), :lockVersion, :createdBy,
                        TIMESTAMP '2026-11-21 08:00:00.123456', 'someone-else', TIMESTAMP '2026-11-22 09:30:00.5',
                        :deleted, CASE WHEN :deleted THEN TIMESTAMP '2026-11-22 09:30:00.5' END)""",
            new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("uid", id.substring(15))
                .addValue("createdBy", createdBy)
                .addValue("lockVersion", lockVersion)
                .addValue("deleted", deleted));
        return id;
    }

    /** A revision recording the submission's row as it is now. */
    static void revision(String submissionId, long version, Long previousVersion, String kind, String command,
                         String actorUserId, String actorSystem, String onBehalfOf) {
        named.update("""
                INSERT INTO journal.submission_revision (submission_id, version, previous_version, kind, command,
                                                 actor_user_id, actor_system, on_behalf_of_user_id, form_data,
                                                 metadata)
                SELECT s.id, :version, :previousVersion, :kind, :command, :actorUserId, :actorSystem, :onBehalfOf,
                       s.form_data, journal.submission_revision_metadata(s)
                FROM data_submission s WHERE s.id = :id""",
            new MapSqlParameterSource()
                .addValue("id", submissionId)
                .addValue("version", version)
                .addValue("previousVersion", previousVersion)
                .addValue("kind", kind)
                .addValue("command", command)
                .addValue("actorUserId", actorUserId)
                .addValue("actorSystem", actorSystem)
                .addValue("onBehalfOf", onBehalfOf));
    }

    /** A held upload as the application keeps it, decided by {@code decidedBy} if not null; returns its uid. */
    static String held(String submittedBy, String state, String decidedBy) {
        String uid = ulid().substring(15);
        named.update("""
                INSERT INTO held_submission (uid, reason, state, activity_uid, org_unit_uid, org_unit_path, form_uid,
                                             form_version_uid, team_uid, assignment_uid, submitted_by, started_at,
                                             received_at, payload, decided_by, decided_at, note, last_modified_date)
                VALUES (:uid, 'BEFORE_GO_LIVE', :state, 'idsActiv001', 'idsOrgUn001', ',idsCountry1,idsOrgUn001',
                        'idsForm0001', 'idsVers0001', 'idsTeam0001', 'idsAssign01', :submittedBy,
                        TIMESTAMPTZ '2026-11-20 05:00:00.25+00', TIMESTAMPTZ '2026-11-20 05:10:00+00',
                        CAST('{"form": "idsForm0001"}' AS jsonb), :decidedBy,
                        CASE WHEN :decided THEN TIMESTAMPTZ '2026-11-21 08:00:00.123456+00' END,
                        CASE WHEN :decided THEN 'a note' END, TIMESTAMPTZ '2026-11-21 08:00:00.123456+00')""",
            new MapSqlParameterSource()
                .addValue("uid", uid)
                .addValue("state", state)
                .addValue("submittedBy", submittedBy)
                .addValue("decidedBy", decidedBy)
                .addValue("decided", decidedBy != null));
        return uid;
    }

    /** The outbox row the application writes for a revision. */
    static void outbox(String submissionId, long version, String eventType) {
        named.update("""
                INSERT INTO outbox (submission_id, submission_serial_number, submission_uid, topic, payload, event_type,
                                    status, attempt, submission_version)
                SELECT id, serial_number, uid, template_version_uid, form_data, :eventType, 'pending', 0, :version
                FROM data_submission WHERE id = :id""",
            Map.of("id", submissionId, "version", version, "eventType", eventType));
    }

    static String ulid() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 26).toUpperCase();
    }
}
