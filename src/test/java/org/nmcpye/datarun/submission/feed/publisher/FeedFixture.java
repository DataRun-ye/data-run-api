package org.nmcpye.datarun.submission.feed.publisher;

import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionTestPurge;
import org.nmcpye.datarun.submission.normalized.DerivedIds;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Configuration, submissions and changes for the publisher's tests, written with plain SQL the way the application
 * writes them: one campaign placement, one form with two versions (a plain section, a repeating section and a nested
 * one), and changes that each write the submission's row, its revision in the journal and its outbox row in one
 * transaction, as {@code SubmissionCommandService}'s persistence layer does. A change can be held open and committed
 * later, as a slow writer's would be. Ids, uids, names and values are invented.
 */
final class FeedFixture {

    static final String FORM_UID = "fpForm00001";
    static final String FORM_ID = "01FDFORM000000000000000001";
    static final String VERSION_1_UID = "fpFormVer01";
    static final String VERSION_1_ID = "01FDFORMVER000000000000001";
    static final String VERSION_2_UID = "fpFormVer02";
    static final String VERSION_2_ID = "01FDFORMVER000000000000002";

    static final String ACTIVITY_ID = "fp-activity";
    static final String ACTIVITY_UID = "fpActivity1";
    static final String ORG_UNIT_ID = "fp-org-unit";
    static final String ORG_UNIT_UID = "fpOrgUnit01";
    static final String TEAM_ID = "fp-team";
    static final String TEAM_UID = "fpTeam00001";
    static final String ASSIGNMENT_ID = "fp-assignment";
    static final String ASSIGNMENT_UID = "fpAssign001";
    /** An activity uid that names no activity: a placement the feed cannot publish (decision A3 requires it). */
    static final String MISSING_ACTIVITY_UID = "fpActivNo01";
    /** An assignment uid that names no assignment: published without an assignment or a team. */
    static final String MISSING_ASSIGNMENT_UID = "fpAssignNo1";
    /** The creator every submission of the fixture stores by id, beside its login in other case ({@code FP-Actor}). */
    static final String ACTOR_ID = "fp-actor";

    static final String NAME_FIELD = "01FDDE00000000000000000001";
    static final String COUNT_FIELD = "01FDDE00000000000000000002";
    static final String ITEM_FIELD = "01FDDE00000000000000000003";
    static final String PART_FIELD = "01FDDE00000000000000000004";

    static final String ROWS_SECTION = DerivedIds.sectionId(FORM_ID, "main.rows");
    static final String PARTS_SECTION = DerivedIds.sectionId(FORM_ID, "main.rows.parts");

    /** Every submission the fixture writes has an id with this prefix and a uid starting with {@code fp}. */
    static final String ID_PREFIX = "01FDSUB";

    private static final AtomicInteger NEXT = new AtomicInteger();

    private final NamedParameterJdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final String url;
    private final String username;
    private final String password;

    FeedFixture(NamedParameterJdbcTemplate jdbc, PlatformTransactionManager transactionManager, String url,
                String username, String password) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactionManager);
        this.url = url;
        this.username = username;
        this.password = password;
    }

    /** A new submission's id and uid. */
    record Ids(String id, String uid) {
    }

    static Ids nextIds() {
        int n = NEXT.incrementAndGet();
        String uid = String.format("fp%09d", n);
        String id = (ID_PREFIX + String.format("%019d", n)).substring(0, 26);
        return new Ids(id, uid);
    }

    /** The placement, the actor, the data elements and the form's two versions, once per database. */
    void ensureConfiguration() {
        tx.executeWithoutResult(status -> {
            UUID rows = canonicalElement("main.rows", "ARRAY", "Repeat", null);
            canonicalElement("main.fp_name", "TEXT", null, null);
            canonicalElement("main.fp_count", "INTEGER", null, null);
            canonicalElement("main.rows.fp_item", "TEXT", null, rows);
        });
        Integer present = jdbc.queryForObject("SELECT count(*) FROM data_template WHERE uid = :uid",
            Map.of("uid", FORM_UID), Integer.class);
        if (present != null && present > 0) {
            return;
        }
        tx.executeWithoutResult(status -> {
            update("INSERT INTO project (id, name, created_by) VALUES ('fp-project', 'fp project', 'fp-test')");
            update("""
                INSERT INTO activity (id, uid, name, project_id, disabled, created_by)
                VALUES ('fp-activity', 'fpActivity1', 'fp activity', 'fp-project', false, 'fp-test')""");
            update("""
                INSERT INTO org_unit (id, uid, code, name, path, parent_id, created_by)
                VALUES ('fp-org-unit', 'fpOrgUnit01', 'FPOU', 'fp org unit', ',fpOrgUnit01', NULL, 'fp-test')""");
            update("""
                INSERT INTO team (id, uid, code, name, activity_id, disabled, form_permissions, created_by)
                VALUES ('fp-team', 'fpTeam00001', 'FPT', 'fp team', 'fp-activity', false, '[]'::jsonb, 'fp-test')""");
            update("""
                INSERT INTO assignment (id, uid, team_id, activity_id, org_unit_id, forms, deleted, created_by)
                VALUES ('fp-assignment', 'fpAssign001', 'fp-team', 'fp-activity', 'fp-org-unit',
                        '["fpForm00001"]'::jsonb, false, 'fp-test')""");
            update("""
                INSERT INTO app_user (id, uid, login, password_hash, activated, lang_key, created_by)
                VALUES ('fp-actor', 'fpActor0001', 'fp-actor', 'x', true, 'en', 'fp-test')""");
            dataElement(NAME_FIELD, "fpDeName001", "fp_name", "Text");
            dataElement(COUNT_FIELD, "fpDeCount01", "fp_count", "Integer");
            dataElement(ITEM_FIELD, "fpDeItem001", "fp_item", "Text");
            dataElement(PART_FIELD, "fpDePart001", "fp_part", "Text");
            jdbc.update("""
                    INSERT INTO data_template (id, uid, code, name, version_uid, version_number, created_by)
                    VALUES (:id, :uid, :uid, 'fp form', :version, 2, 'fp-test')""",
                Map.of("id", FORM_ID, "uid", FORM_UID, "version", VERSION_2_UID));
            String sections = """
                [{"id": "main", "name": "main", "path": "main", "repeatable": false},
                 {"id": "rows", "name": "rows", "path": "main.rows", "parent": "main", "repeatable": true},
                 {"id": "parts", "name": "parts", "path": "main.rows.parts", "parent": "rows", "repeatable": true}]""";
            version(VERSION_1_ID, VERSION_1_UID, 1, sections, """
                [{"id": "fpDeName001", "name": "fp_name", "path": "main.fpDeName001", "type": "Text"},
                 {"id": "fpDeItem001", "name": "fp_item", "path": "main.rows.fpDeItem001", "type": "Text"},
                 {"id": "fpDePart001", "name": "fp_part", "path": "main.rows.parts.fpDePart001", "type": "Text"}]""");
            version(VERSION_2_ID, VERSION_2_UID, 2, sections, """
                [{"id": "fpDeName001", "name": "fp_name", "path": "main.fpDeName001", "type": "Text"},
                 {"id": "fpDeCount01", "name": "fp_count", "path": "main.fpDeCount01", "type": "Integer"},
                 {"id": "fpDeItem001", "name": "fp_item", "path": "main.rows.fpDeItem001", "type": "Text"},
                 {"id": "fpDePart001", "name": "fp_part", "path": "main.rows.parts.fpDePart001", "type": "Text"}]""");
        });
    }

    /** A field definition of the ETL's, so that tall and events have something to write for the form. */
    private UUID canonicalElement(String path, String dataType, String semanticType, UUID parentRepeat) {
        UUID id = UUID.nameUUIDFromBytes((FORM_UID + "|" + path).getBytes(StandardCharsets.UTF_8));
        String safeName = path.replace('.', '_');
        jdbc.update("""
                INSERT INTO canonical_element (id, template_uid, preferred_name, safe_name, data_type, semantic_type,
                                               canonical_path, json_data_paths, parent_repeat_id, created_date)
                VALUES (:id, :template, :name, :safeName, :dataType, :semanticType, :path, CAST(:paths AS jsonb),
                        :parent, now())
                ON CONFLICT (id) DO NOTHING""",
            new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
                .addValue("id", id)
                .addValue("template", FORM_UID)
                .addValue("name", safeName)
                .addValue("safeName", safeName)
                .addValue("dataType", dataType)
                .addValue("semanticType", semanticType)
                .addValue("path", path)
                .addValue("paths", "[\"" + path + "\"]")
                .addValue("parent", parentRepeat == null ? null : parentRepeat.toString()));
        return id;
    }

    private void dataElement(String id, String uid, String name, String type) {
        jdbc.update("""
                INSERT INTO data_element (id, uid, code, name, type, created_by)
                VALUES (:id, :uid, :uid, :name, :type, 'fp-test')""",
            Map.of("id", id, "uid", uid, "name", name, "type", type));
    }

    private void version(String id, String uid, int number, String sections, String fields) {
        jdbc.update("""
                INSERT INTO data_template_version
                    (id, uid, template_uid, version_number, sections, fields, data_template_id, created_by)
                VALUES (:id, :uid, :formUid, :number, CAST(:sections AS jsonb), CAST(:fields AS jsonb), :formId,
                        'fp-test')""",
            Map.of("id", id, "uid", uid, "formUid", FORM_UID, "number", number, "sections", sections,
                "fields", fields, "formId", FORM_ID));
    }

    private void update(String sql) {
        jdbc.update(sql, Map.of());
    }

    /** A document of the form: a name, a count, and rows given as {@code id:item} with optional parts. */
    static String document(String name, int count, String... rows) {
        StringBuilder json = new StringBuilder();
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append(rows[i]);
        }
        return """
            {"main": {"fp_name": "%s", "fp_count": %d, "rows": [%s]}}""".formatted(name, count, json);
    }

    /** One row of {@link #document}, with its parts given as {@code id:part}. */
    static String row(String id, String item, String... parts) {
        StringBuilder json = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String[] part = parts[i].split(":", 2);
            if (i > 0) {
                json.append(',');
            }
            json.append("""
                {"_id": "%s", "fp_part": "%s"}""".formatted(part[0], part[1]));
        }
        String nested = parts.length == 0 ? "" : ", \"parts\": [" + json + "]";
        return """
            {"_id": "%s", "fp_item": "%s"%s}""".formatted(id, item, nested);
    }

    /** One change in a transaction of its own: open until {@link #commit}, as a slow writer's would be. */
    final class Change implements AutoCloseable {
        private final Connection connection;

        private Change() throws SQLException {
            connection = DriverManager.getConnection(url, username, password);
            connection.setAutoCommit(false);
        }

        void commit() throws SQLException {
            connection.commit();
        }

        @Override
        public void close() throws SQLException {
            try {
                connection.rollback();
            } finally {
                connection.close();
            }
        }
    }

    /** Creates a submission with this document, pinned to version 2, committed. */
    Ids create(String document) {
        Ids ids = nextIds();
        create(ids, document, VERSION_2_UID, ACTIVITY_UID);
        return ids;
    }

    /** Creates a submission of this activity, by uid, in the fixture's org unit and on its assignment, committed. */
    void create(Ids ids, String document, String versionUid, String activityUid) {
        create(ids, document, versionUid, activityUid, ORG_UNIT_UID, ASSIGNMENT_UID);
    }

    /** Creates a submission pinned to version 2, placed by these uids, committed. */
    void createPlaced(Ids ids, String document, String activityUid, String orgUnitUid, String assignmentUid) {
        create(ids, document, VERSION_2_UID, activityUid, orgUnitUid, assignmentUid);
    }

    /** Creates a submission of another form, by its uid and its version's, placed as the fixture's, committed. */
    void createOfForm(Ids ids, String formUid, String versionUid, String document) {
        create(ids, document, formUid, versionUid, ACTIVITY_UID, ORG_UNIT_UID, ASSIGNMENT_UID);
    }

    private void create(Ids ids, String document, String versionUid, String activityUid, String orgUnitUid,
                        String assignmentUid) {
        create(ids, document, FORM_UID, versionUid, activityUid, orgUnitUid, assignmentUid);
    }

    private void create(Ids ids, String document, String formUid, String versionUid, String activityUid,
                        String orgUnitUid, String assignmentUid) {
        try (Change change = new Change()) {
            create(change, ids, document, formUid, versionUid, activityUid, orgUnitUid, assignmentUid);
            change.commit();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Creates a submission in a change left open. */
    Change createOpen(Ids ids, String document) throws SQLException {
        Change change = new Change();
        create(change, ids, document, FORM_UID, VERSION_2_UID, ACTIVITY_UID, ORG_UNIT_UID, ASSIGNMENT_UID);
        return change;
    }

    private void create(Change change, Ids ids, String document, String formUid, String versionUid,
                        String activityUid, String orgUnitUid, String assignmentUid) throws SQLException {
        try (PreparedStatement insert = change.connection.prepareStatement("""
            INSERT INTO data_submission (id, uid, template_uid, template_version_uid, template_version_no,
                                         assignment_uid, activity_uid, team_uid, org_unit_uid, status, form_data,
                                         lock_version, created_by, created_by_user_id, created_date,
                                         last_modified_by, last_modified_date, deleted, start_entry_time,
                                         finished_entry_time)
            VALUES (?, ?, ?, ?, 2, ?, ?, ?, ?, NULL, CAST(? AS jsonb), 0, 'FP-Actor', 'fp-actor',
                    timezone('UTC', now()), 'fp-test', timezone('UTC', now()), false,
                    timezone('UTC', now()) - interval '10 minutes',
                    timezone('UTC', now()) - interval '5 minutes')""")) {
            insert.setString(1, ids.id());
            insert.setString(2, ids.uid());
            insert.setString(3, formUid);
            insert.setString(4, versionUid);
            insert.setString(5, assignmentUid);
            insert.setString(6, activityUid);
            insert.setString(7, TEAM_UID);
            insert.setString(8, orgUnitUid);
            insert.setString(9, document);
            insert.executeUpdate();
        }
        revisionAndOutbox(change, ids.id(), "CREATE", "SAVE");
    }

    /** Replaces the submission's document, committed: an upload that applies. */
    void update(Ids ids, String document) {
        try (Change change = updateOpen(ids, document)) {
            change.commit();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Replaces the submission's document in a change left open. */
    Change updateOpen(Ids ids, String document) throws SQLException {
        Change change = new Change();
        try (PreparedStatement update = change.connection.prepareStatement("""
            UPDATE data_submission SET form_data = CAST(? AS jsonb), lock_version = lock_version + 1,
                                       last_modified_date = timezone('UTC', now())
            WHERE id = ?""")) {
            update.setString(1, document);
            update.setString(2, ids.id());
            update.executeUpdate();
        }
        revisionAndOutbox(change, ids.id(), "UPDATE", "SAVE");
        return change;
    }

    /** Deletes the submission, committed: an admin delete. */
    void delete(Ids ids) {
        try (Change change = new Change()) {
            try (PreparedStatement update = change.connection.prepareStatement("""
                UPDATE data_submission SET deleted = true, deleted_at = timezone('UTC', now()),
                                           lock_version = lock_version + 1,
                                           last_modified_date = timezone('UTC', now())
                WHERE id = ?""")) {
                update.setString(1, ids.id());
                update.executeUpdate();
            }
            revisionAndOutbox(change, ids.id(), "DELETE", "DELETE");
            change.commit();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The revision of the submission's stored state and the outbox row naming it, as the persistence layer writes. */
    private static void revisionAndOutbox(Change change, String id, String kind, String eventType)
        throws SQLException {
        try (PreparedStatement revision = change.connection.prepareStatement("""
            INSERT INTO journal.submission_revision (submission_id, version, previous_version, kind, command,
                                                     actor_user_id, form_data, metadata)
            SELECT s.id, s.lock_version, CASE WHEN ? = 'CREATE' THEN NULL ELSE s.lock_version - 1 END, ?, 'UPLOAD',
                   'fp-actor', s.form_data, journal.submission_revision_metadata(s)
            FROM data_submission s WHERE s.id = ?""")) {
            revision.setString(1, kind);
            revision.setString(2, kind);
            revision.setString(3, id);
            revision.executeUpdate();
        }
        try (PreparedStatement outbox = change.connection.prepareStatement("""
            INSERT INTO outbox (submission_id, submission_serial_number, submission_uid, topic, payload, event_type,
                                status, attempt, submission_version)
            SELECT id, serial_number, uid, template_version_uid, form_data, ?, 'pending', 0, lock_version
            FROM data_submission WHERE id = ?""")) {
            outbox.setString(1, eventType);
            outbox.setString(2, id);
            outbox.executeUpdate();
        }
    }

    /** Stores the activity that {@link #MISSING_ACTIVITY_UID} names, so submissions of it become publishable. */
    void fixPlacement() {
        tx.executeWithoutResult(status -> update("""
            INSERT INTO activity (id, uid, name, project_id, disabled, created_by)
            VALUES ('fp-activity-2', 'fpActivNo01', 'fp activity 2', 'fp-project', false, 'fp-test')
            ON CONFLICT (id) DO NOTHING"""));
    }

    /** Removes what {@link #fixPlacement} stored. */
    void unfixPlacement() {
        tx.executeWithoutResult(status -> update("DELETE FROM activity WHERE id = 'fp-activity-2'"));
    }

    /**
     * Makes every write to an analytics table ({@code tall_canonical} or {@code events}) raise an error, as a failing
     * projection would, until {@link #mendLegacyWrites}.
     */
    void failLegacyWrites(String table) {
        tx.executeWithoutResult(status -> {
            jdbc.getJdbcTemplate().execute("""
                CREATE OR REPLACE FUNCTION fd_test_fail() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                  RAISE EXCEPTION 'injected % failure', TG_TABLE_NAME;
                END $$""");
            jdbc.getJdbcTemplate().execute("DROP TRIGGER IF EXISTS fd_test_fail ON analytics." + table);
            jdbc.getJdbcTemplate().execute("CREATE TRIGGER fd_test_fail BEFORE INSERT OR UPDATE ON analytics." + table
                + " FOR EACH ROW EXECUTE FUNCTION fd_test_fail()");
        });
    }

    /** Removes what {@link #failLegacyWrites} installed. */
    void mendLegacyWrites() {
        tx.executeWithoutResult(status -> {
            jdbc.getJdbcTemplate().execute("DROP TRIGGER IF EXISTS fd_test_fail ON analytics.tall_canonical");
            jdbc.getJdbcTemplate().execute("DROP TRIGGER IF EXISTS fd_test_fail ON analytics.events");
            jdbc.getJdbcTemplate().execute("DROP FUNCTION IF EXISTS fd_test_fail()");
        });
    }

    /** Makes every write to the feed's pending changes fail, as a broken table would. */
    void failPendingWrites() {
        tx.executeWithoutResult(status -> {
            jdbc.getJdbcTemplate().execute("""
                CREATE OR REPLACE FUNCTION fp_test_fail_pending() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                  RAISE EXCEPTION 'injected pending failure';
                END $$""");
            jdbc.getJdbcTemplate().execute("DROP TRIGGER IF EXISTS fp_test_fail_pending ON feed_ops.pending");
            jdbc.getJdbcTemplate().execute("CREATE TRIGGER fp_test_fail_pending BEFORE INSERT OR UPDATE ON "
                + "feed_ops.pending FOR EACH ROW EXECUTE FUNCTION fp_test_fail_pending()");
        });
    }

    /** Removes what {@link #failPendingWrites} installed. */
    void mendPendingWrites() {
        tx.executeWithoutResult(status -> {
            jdbc.getJdbcTemplate().execute("DROP TRIGGER IF EXISTS fp_test_fail_pending ON feed_ops.pending");
            jdbc.getJdbcTemplate().execute("DROP FUNCTION IF EXISTS fp_test_fail_pending()");
        });
    }

    /** Ends the wait of the submission's outbox rows, as time passing would. */
    void endOutboxWaits(Ids ids) {
        execute("UPDATE outbox SET next_attempt_at = localtimestamp - interval '1 second' WHERE submission_id = :id",
            Map.of("id", ids.id()));
    }

    /** The submission's outbox rows: status, attempt and last error, in order. */
    List<Map<String, Object>> outboxRows(Ids ids) {
        return jdbc.queryForList("""
                SELECT status, attempt, last_error FROM outbox WHERE submission_id = :id ORDER BY outbox_id""",
            Map.of("id", ids.id()));
    }

    /** The submission's head version in the journal. */
    long head(Ids ids) {
        return jdbc.queryForObject("SELECT max(version) FROM journal.submission_revision WHERE submission_id = :id",
            Map.of("id", ids.id()), Long.class);
    }

    /** The feed's record of the submission, or an empty map. */
    Map<String, Object> record(Ids ids) {
        List<Map<String, Object>> records = jdbc.queryForList("""
                SELECT position, version, deleted, form_id, form_version_id, activity_id, subject_type, subject_id,
                       assignment_id, team_id, created_by_user_id, field_values::text AS field_values,
                       unmapped_values::text AS unmapped_values, unresolved_values::text AS unresolved_values,
                       created_at, entered_start_at, entered_end_at, changed_at, published_at
                FROM feed.submission WHERE id = :id""",
            Map.of("id", ids.id()));
        return records.isEmpty() ? Map.of() : records.get(0);
    }

    /** The feed's row records of the submission, by row id. */
    List<Map<String, Object>> rows(Ids ids) {
        return jdbc.queryForList("""
                SELECT id, position, changed_in_version, deleted, id_origin, parent_row_id, section_id, row_index,
                       field_values::text AS field_values, unmapped_values::text AS unmapped_values,
                       unresolved_values::text AS unresolved_values
                FROM feed.submission_row WHERE submission_id = :id ORDER BY id""",
            Map.of("id", ids.id()));
    }

    /** The submission's pending change, or an empty map. */
    Map<String, Object> pending(Ids ids) {
        List<Map<String, Object>> pending = jdbc.queryForList(
            "SELECT attempts, reason, dead_at, next_attempt_at FROM feed_ops.pending WHERE submission_id = :id",
            Map.of("id", ids.id()));
        return pending.isEmpty() ? Map.of() : pending.get(0);
    }

    /** The status of the submission's outbox rows, in order. */
    List<String> outboxStatuses(Ids ids) {
        return jdbc.queryForList("SELECT status FROM outbox WHERE submission_id = :id ORDER BY outbox_id",
            Map.of("id", ids.id()), String.class);
    }

    long count(String sql, Map<String, ?> params) {
        Long n = jdbc.queryForObject(sql, params, Long.class);
        return n == null ? 0 : n;
    }

    /**
     * Stores another creator for the submission: its user id, or none, as for a submission migrated from MongoDB, and
     * its login text.
     */
    void creator(Ids ids, String userId, String login) {
        Map<String, String> params = new HashMap<>();
        params.put("userId", userId);
        params.put("login", login);
        params.put("id", ids.id());
        execute("UPDATE data_submission SET created_by_user_id = CAST(:userId AS varchar), created_by = :login "
            + "WHERE id = :id", params);
    }

    /** Runs SQL in a committed transaction of its own. */
    void execute(String sql, Map<String, ?> params) {
        tx.executeWithoutResult(status -> jdbc.update(sql, params));
    }

    /**
     * Records the first publication as completed, as one that wrote every head would: from then on reconcile also
     * publishes the submissions the feed lacks. {@link #clean} removes it with the rest of the freshness record.
     */
    void firstPublicationCompleted() {
        execute("""
            INSERT INTO feed.freshness (feed, backlog, pending, dead, checked_at, first_publication_completed_at)
            VALUES ('submissions', 0, 0, 0, now(), now())
            ON CONFLICT (feed) DO UPDATE SET first_publication_completed_at = now()""", Map.of());
    }

    /** Whether the first publication has completed: {@code first_publication_completed_at} is set. */
    boolean firstPublicationIsComplete() {
        return count("""
            SELECT count(*) FROM feed.freshness
            WHERE feed = 'submissions' AND first_publication_completed_at IS NOT NULL""", Map.of()) == 1;
    }

    /** A connection of its own, outside the pool. */
    Connection connect() throws SQLException {
        return DriverManager.getConnection(url, username, password);
    }

    /** Whether a query on a connection of its own returns at least one row. */
    boolean exists(Connection connection, String sql) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql); ResultSet rows = statement.executeQuery()) {
            return rows.next();
        }
    }

    /**
     * Removes everything the publisher's tests read or write: the outbox and the ETL's bookkeeping (as the ETL's own
     * tests do), the fixture's tall rows and events, the feed's submission streams and freshness, feed_ops, and the
     * fixture's submissions.
     */
    void clean() {
        mendLegacyWrites();
        mendPendingWrites();
        tx.executeWithoutResult(status -> {
            update("DELETE FROM outbox_processing");
            update("DELETE FROM outbox");
            update("DELETE FROM etl_runs");
            update("DELETE FROM analytics.tall_canonical WHERE submission_uid LIKE 'fp%'");
            update("DELETE FROM analytics.events WHERE submission_uid LIKE 'fp%'");
            update("DELETE FROM feed.submission_row");
            update("DELETE FROM feed.submission");
            update("DELETE FROM feed.freshness");
            update("DELETE FROM feed_ops.pending");
            update("DELETE FROM feed_ops.republish");
            update("DELETE FROM feed_ops.normalization_flags");
            update("DELETE FROM feed_ops.first_publication");
            SubmissionTestPurge.purge(jdbc, "s.id LIKE :prefix", Map.of("prefix", ID_PREFIX + "%"));
        });
    }
}
