package org.nmcpye.datarun.jpa.datasubmission.revision;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Types;
import java.util.List;
import java.util.Map;

/**
 * Submissions and their journal items for the journal's tests, written with plain SQL in committed transactions: the
 * configuration rows a submission's uids name (a project, an activity, an org unit, a team, an assignment, a form and
 * its version), users who act, rows of {@code data_submission} as JPA writes them, schema-0 items as the write path
 * copies them from the row, and items of other shapes and types as later images append them. Every row it writes
 * carries its prefix, so {@link #purge()} removes exactly them.
 *
 * <p>Uids are at most 11 characters; the prefix is at most 4.</p>
 */
public final class JournalFixture {

    private final NamedParameterJdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final String prefix;

    /** The ids of the configuration rows, each named by uid {@code <prefix><what>}, padded. */
    public final String activityId;
    public final String orgUnitId;
    public final String teamId;
    public final String assignmentId;
    public final String formId;
    public final String formVersionId;
    /** A second assignment, of another team and org unit in the same activity. */
    public final String otherAssignmentId;
    public final String otherOrgUnitId;
    public final String otherTeamId;

    public JournalFixture(NamedParameterJdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                          String prefix) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactionManager);
        this.prefix = prefix;
        this.activityId = id("activity");
        this.orgUnitId = id("orgunit");
        this.teamId = id("team");
        this.assignmentId = id("assign");
        this.formId = id("form");
        this.formVersionId = id("version");
        this.otherAssignmentId = id("assign2");
        this.otherOrgUnitId = id("orgunit2");
        this.otherTeamId = id("team2");
    }

    /** The id of a configuration row or user, from its name. */
    public String id(String what) {
        return (prefix + "-" + what).toLowerCase();
    }

    /** The uid a row of this name is stored by: 11 characters. */
    public String uid(String what) {
        return (prefix + what + "00000000000").substring(0, 11);
    }

    /** The configuration rows a submission names, and the users who act. */
    public void seed(String... users) {
        tx.executeWithoutResult(status -> {
            update("INSERT INTO project (id, name, created_by) VALUES (:id, 'journal test', :by)",
                Map.of("id", id("project"), "by", by()));
            update("""
                INSERT INTO activity (id, uid, name, project_id, disabled, created_by)
                VALUES (:id, :uid, 'journal test activity', :project, false, :by)""",
                Map.of("id", activityId, "uid", uid("activity"), "project", id("project"), "by", by()));
            for (String[] place : List.of(new String[]{orgUnitId, "ou"}, new String[]{otherOrgUnitId, "ou2"})) {
                update("""
                    INSERT INTO org_unit (id, uid, code, name, path, parent_id, created_by)
                    VALUES (:id, :uid, :uid, 'a village', ',' || :uid, NULL, :by)""",
                    Map.of("id", place[0], "uid", uid(place[1]), "by", by()));
            }
            for (String[] team : List.of(new String[]{teamId, "team"}, new String[]{otherTeamId, "team2"})) {
                update("""
                    INSERT INTO team (id, uid, code, name, activity_id, disabled, form_permissions, created_by)
                    VALUES (:id, :uid, :uid, 'a team', :activity, false, '[]'::jsonb, :by)""",
                    Map.of("id", team[0], "uid", uid(team[1]), "activity", activityId, "by", by()));
            }
            assignment(assignmentId, uid("assign"), teamId, orgUnitId);
            assignment(otherAssignmentId, uid("assign2"), otherTeamId, otherOrgUnitId);
            update("""
                INSERT INTO data_template (id, uid, code, name, version_uid, version_number, created_by)
                VALUES (:id, :uid, :uid, 'journal test form', :version, 1, :by)""",
                Map.of("id", formId, "uid", uid("form"), "version", uid("version"), "by", by()));
            update("""
                INSERT INTO data_template_version (id, uid, template_uid, version_number, sections, fields,
                                                   data_template_id, created_by)
                VALUES (:id, :uid, :form, 1, '[]'::jsonb, '[]'::jsonb, :formId, :by)""",
                Map.of("id", formVersionId, "uid", uid("version"), "form", uid("form"), "formId", formId,
                    "by", by()));
            for (String user : users) {
                update("""
                    INSERT INTO app_user (id, uid, login, password_hash, activated, lang_key, created_by)
                    VALUES (:id, :uid, :login, 'x', true, 'en', :by)""",
                    Map.of("id", id(user), "uid", uid(user), "login", login(user), "by", by()));
            }
        });
    }

    private void assignment(String id, String uid, String team, String orgUnit) {
        update("""
            INSERT INTO assignment (id, uid, team_id, activity_id, org_unit_id, forms, deleted, created_by)
            VALUES (:id, :uid, :team, :activity, :orgUnit, '[]'::jsonb, false, :by)""",
            Map.of("id", id, "uid", uid, "team", team, "activity", activityId, "orgUnit", orgUnit, "by", by()));
    }

    /** A user's login. */
    public String login(String user) {
        return (prefix + "-" + user + "-login").toLowerCase();
    }

    /**
     * A row of {@code data_submission} at version 0, as JPA writes it (UTC times), naming the fixture's form, version
     * and first assignment by uid, with copied labels and entry times; returns its id.
     */
    public String row(String name, String document) {
        String id = submissionId(name);
        tx.executeWithoutResult(status -> jdbc.update("""
                INSERT INTO data_submission (id, uid, template_uid, template_version_uid, template_version_no,
                                             assignment_uid, activity_uid, team_uid, team_code, org_unit_uid,
                                             org_unit_code, org_unit_name, status, start_entry_time,
                                             finished_entry_time, form_data, lock_version, created_by,
                                             created_by_user_id, created_date, last_modified_by, last_modified_date,
                                             deleted)
                VALUES (:id, :uid, :form, :version, 1, :assignment, :activity, :team, 'T1', :orgUnit, 'OU1',
                        'a village', 'DONE', TIMESTAMP '2026-11-20 05:00:00.25', TIMESTAMP '2026-11-20 05:10:00',
                        CAST(:document AS jsonb), 0, :by, NULL, TIMESTAMP '2026-11-21 08:00:00.123456', :by,
                        TIMESTAMP '2026-11-22 09:30:00.5', false)""",
            new MapSqlParameterSource().addValue("id", id).addValue("uid", clientUid(name))
                .addValue("form", uid("form")).addValue("version", uid("version"))
                .addValue("assignment", uid("assign")).addValue("activity", uid("activity"))
                .addValue("team", uid("team")).addValue("orgUnit", uid("ou"))
                .addValue("document", document).addValue("by", by())));
        return id;
    }

    /** The id of the submission of this name. */
    public String submissionId(String name) {
        return (prefix + "S" + name + "00000000000000000000000000").substring(0, 26).toUpperCase();
    }

    /** The uid an installed phone names the submission of this name by. */
    public String clientUid(String name) {
        return (prefix + name + "00000000000").substring(0, 11);
    }

    /** Changes the row as SQL: any {@code SET} list; the version is raised by one unless {@code raise} is false. */
    public void change(String id, String set, Map<String, ?> params, boolean raise) {
        MapSqlParameterSource source = new MapSqlParameterSource(params).addValue("id", id);
        tx.executeWithoutResult(status -> jdbc.update("UPDATE data_submission SET " + set
            + (raise ? ", lock_version = lock_version + 1" : "") + " WHERE id = :id", source));
    }

    /**
     * A schema-0 item, as the write path appends it after a change: the row's state copied by the database, at the
     * row's version, naming the head as previous.
     */
    public void legacyItem(String id, String kind, String command, String actor, String onBehalfOf, String reason) {
        tx.executeWithoutResult(status -> jdbc.update("""
                INSERT INTO journal.submission_revision (submission_id, version, previous_version, kind, command,
                                                         actor_user_id, on_behalf_of_user_id, reason, form_data,
                                                         metadata)
                SELECT s.id, s.lock_version,
                       (SELECT max(h.version) FROM journal.submission_revision h WHERE h.submission_id = s.id),
                       :kind, :command, :actor, :onBehalfOf, :reason, s.form_data,
                       journal.submission_revision_metadata(s)
                FROM data_submission s WHERE s.id = :id""",
            new MapSqlParameterSource().addValue("id", id).addValue("kind", kind).addValue("command", command)
                .addValue("actor", actor == null ? null : id(actor), Types.VARCHAR)
                .addValue("onBehalfOf", onBehalfOf == null ? null : id(onBehalfOf), Types.VARCHAR)
                .addValue("reason", reason, Types.VARCHAR)));
    }

    /** A schema-0 baseline of the row, as Liquibase records one: by the system, jumping to the row's version. */
    public void baseline(String id, String command) {
        tx.executeWithoutResult(status -> jdbc.update("""
                INSERT INTO journal.submission_revision (submission_id, version, previous_version, kind, command,
                                                         actor_system, form_data, metadata)
                SELECT s.id, s.lock_version,
                       (SELECT max(h.version) FROM journal.submission_revision h WHERE h.submission_id = s.id),
                       'BASELINE', :command, 'MIGRATION', s.form_data, journal.submission_revision_metadata(s)
                FROM data_submission s WHERE s.id = :id""",
            new MapSqlParameterSource().addValue("id", id).addValue("command", command)));
    }

    /**
     * An item of another shape or type, as a later image appends it, at the row's version (raised first): its payload
     * and detail as given, its envelope's command and actor.
     */
    public void item(String id, String itemType, int payloadSchema, String command, String actor, String payload,
                     String detail) {
        tx.executeWithoutResult(status -> {
            jdbc.update("UPDATE data_submission SET lock_version = lock_version + 1 WHERE id = :id", Map.of("id", id));
            jdbc.update("""
                    INSERT INTO journal.submission_revision (submission_id, version, previous_version, item_type,
                                                             command, actor_user_id, payload_schema, payload, detail)
                    SELECT s.id, s.lock_version,
                           (SELECT max(h.version) FROM journal.submission_revision h WHERE h.submission_id = s.id),
                           :itemType, :command, :actor, :schema, CAST(:payload AS jsonb), CAST(:detail AS jsonb)
                    FROM data_submission s WHERE s.id = :id""",
                new MapSqlParameterSource().addValue("id", id).addValue("itemType", itemType)
                    .addValue("command", command).addValue("actor", id(actor)).addValue("schema", payloadSchema)
                    .addValue("payload", payload, Types.VARCHAR).addValue("detail", detail, Types.VARCHAR));
        });
    }

    /** Removes every row this fixture wrote: submissions with their items, configuration, users. */
    public void purge() {
        tx.executeWithoutResult(status -> {
            SubmissionTestPurge.purge(jdbc, "s.created_by = :by OR s.id LIKE :ids",
                Map.of("by", by(), "ids", (prefix + "S").toUpperCase() + "%"));
            update("DELETE FROM assignment WHERE created_by = :by", Map.of("by", by()));
            update("DELETE FROM team WHERE created_by = :by", Map.of("by", by()));
            update("DELETE FROM org_unit WHERE created_by = :by", Map.of("by", by()));
            update("DELETE FROM activity WHERE created_by = :by", Map.of("by", by()));
            update("DELETE FROM project WHERE created_by = :by", Map.of("by", by()));
            update("DELETE FROM data_template_version WHERE created_by = :by", Map.of("by", by()));
            update("DELETE FROM data_template WHERE created_by = :by", Map.of("by", by()));
            update("DELETE FROM app_user WHERE created_by = :by", Map.of("by", by()));
        });
    }

    private String by() {
        return "journal-test-" + prefix.toLowerCase();
    }

    private void update(String sql, Map<String, ?> params) {
        jdbc.update(sql, params);
    }
}
