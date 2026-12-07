package org.nmcpye.datarun.etl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.etl.orchestrator.EtlOrchestrator;
import org.nmcpye.datarun.jpa.datasubmission.revision.JournalFixture;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The old analytics' output for a fixed set of submissions, against a golden dump: every row the ETL writes to
 * {@code analytics.events} and {@code analytics.tall_canonical}, every column but those a run makes up (its times,
 * claim and outbox ids; the serial number is named by its submission, the delete time by whether it is set). The
 * submissions are written as the write path writes them, their journals as it records them: a creation, two updates
 * (the second moving the submission to another assignment, by another user), an admin delete, a re-send onto a deleted
 * submission, a baseline, a held release, and a submission without entry times.
 *
 * <p>The dump was recorded by the old analytics' adapter as it read before the journal's API (the head's stored
 * metadata), and is compared, unchanged, after it reads through the API: the before and after of release E. Run with
 * {@code -Dold-analytics.golden.write=true} to record it again, which only a change that means to change this output
 * may do.</p>
 */
@EtlIntegrationTest
class OldAnalyticsOutputIT {

    private static final Path GOLDEN = Path.of("src", "test", "resources", "golden", "old-analytics", "output.json");

    @Autowired
    private EtlOrchestrator orchestrator;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private EtlFixture etl;
    private JournalFixture journal;

    @BeforeEach
    void setUp() {
        etl = new EtlFixture(jdbc, transactionManager);
        journal = new JournalFixture(jdbc, transactionManager, "etlG");
        etl.clean();
        journal.purge();
        journal.seed("uploader", "admin", "other");
        etl.defineTemplate(journal.uid("form"));
    }

    @AfterEach
    void tearDown() {
        etl.clean();
        journal.purge();
    }

    @Test
    void theOldAnalyticsWriteWhatTheyWroteBeforeTheJournalsApi() throws IOException {
        String created = journal.row("created", EtlFixture.formData(journal.clientUid("created"), 2));
        journal.change(created, "created_by_user_id = :u", Map.of("u", journal.id("uploader")), false);
        journal.legacyItem(created, "CREATE", "UPLOAD", "uploader", null, null);
        etl.outbox(journal.clientUid("created"), "SAVE");

        String updated = journal.row("updated", EtlFixture.formData(journal.clientUid("updated"), 1));
        journal.legacyItem(updated, "CREATE", "UPLOAD", "uploader", null, null);
        etl.outbox(journal.clientUid("updated"), "SAVE");
        journal.change(updated, "form_data = CAST(:d AS jsonb), status = 'IN_PROGRESS'",
            Map.of("d", EtlFixture.formData(journal.clientUid("updated"), 3)), true);
        journal.legacyItem(updated, "UPDATE", "UPLOAD", "uploader", null, null);
        etl.outbox(journal.clientUid("updated"), "UPDATE");
        journal.change(updated, """
            assignment_uid = :assignment, team_uid = :team, org_unit_uid = :orgUnit, team_code = 'T2',
            org_unit_code = 'OU2', org_unit_name = 'another village'""",
            Map.of("assignment", journal.uid("assign2"), "team", journal.uid("team2"),
                "orgUnit", journal.uid("ou2")), true);
        journal.legacyItem(updated, "UPDATE", "UPLOAD", "other", null, null);
        etl.outbox(journal.clientUid("updated"), "UPDATE");

        String deleted = journal.row("deleted", EtlFixture.formData(journal.clientUid("deleted"), 1));
        journal.legacyItem(deleted, "CREATE", "UPLOAD", "uploader", null, null);
        etl.outbox(journal.clientUid("deleted"), "SAVE");
        journal.change(deleted, "deleted = true, deleted_at = TIMESTAMP '2026-11-23 10:00:00'", Map.of(), true);
        journal.legacyItem(deleted, "DELETE", "ADMIN_DELETE", "admin", null, null);
        etl.outbox(journal.clientUid("deleted"), "DELETE");

        String resent = journal.row("resent", EtlFixture.formData(journal.clientUid("resent"), 1));
        journal.legacyItem(resent, "CREATE", "UPLOAD", "uploader", null, null);
        etl.outbox(journal.clientUid("resent"), "SAVE");
        journal.change(resent, "deleted = true", Map.of(), true);
        journal.legacyItem(resent, "DELETE", "ADMIN_DELETE", "admin", null, null);
        journal.change(resent, "form_data = CAST(:d AS jsonb)",
            Map.of("d", EtlFixture.formData(journal.clientUid("resent"), 2)), true);
        journal.legacyItem(resent, "UPDATE", "UPLOAD", "uploader", null, null);
        etl.outbox(journal.clientUid("resent"), "DELETE");

        String baseline = journal.row("baseline", EtlFixture.formData(journal.clientUid("baseline"), 2));
        journal.change(baseline, "lock_version = 3", Map.of(), false);
        journal.baseline(baseline, "MIGRATION");
        etl.outbox(journal.clientUid("baseline"), "SAVE");

        String released = journal.row("released", EtlFixture.formData(journal.clientUid("released"), 1));
        journal.change(released, "created_by_user_id = :u", Map.of("u", journal.id("uploader")), false);
        journal.legacyItem(released, "CREATE", "HELD_RELEASE", "admin", "uploader", "area went live");
        etl.outbox(journal.clientUid("released"), "SAVE");

        String noTimes = journal.row("noTimes", EtlFixture.formData(journal.clientUid("noTimes"), 0));
        journal.change(noTimes, "start_entry_time = NULL, finished_entry_time = NULL", Map.of(), false);
        journal.legacyItem(noTimes, "CREATE", "LEGACY_UPLOAD", "other", null, null);
        etl.outbox(journal.clientUid("noTimes"), "SAVE");

        for (int run = 0; run < 5 && pending() > 0; run++) {
            orchestrator.runOnce("old-analytics-golden", 100);
        }
        assertThat(pending()).as("every outbox row processed").isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox WHERE status <> 'success'", Map.of(), Long.class))
            .as("every outbox row a success").isZero();

        String dump = dump();
        if (Boolean.getBoolean("old-analytics.golden.write")) {
            Files.createDirectories(GOLDEN.getParent());
            Files.writeString(GOLDEN, dump, StandardCharsets.UTF_8);
        }
        assertThat(dump).isEqualTo(Files.readString(GOLDEN, StandardCharsets.UTF_8));
    }

    private long pending() {
        Long n = jdbc.queryForObject("SELECT count(*) FROM outbox WHERE status = 'pending'", Map.of(), Long.class);
        return n == null ? 0 : n;
    }

    /** Both tables' rows for the fixture's submissions, in a fixed order, made-up values named. */
    private String dump() throws IOException {
        Map<String, Object> dump = new LinkedHashMap<>();
        Map<String, String> serials = new LinkedHashMap<>();
        jdbc.query("SELECT uid, serial_number FROM data_submission WHERE created_by = :by ORDER BY uid",
            Map.of("by", "journal-test-etlg"),
            rs -> {
                serials.put(rs.getString("serial_number"), "serial of " + rs.getString("uid"));
            });
        dump.put("events", rows("""
            SELECT event_id, event_type, submission_uid, submission_id, submission_serial::text AS submission_serial,
                   parent_event_id, event_ce_id::text AS event_ce_id, assignment_uid, activity_uid, org_unit_uid,
                   team_uid, template_uid, submission_creation_time::text AS submission_creation_time,
                   start_time::text AS start_time, created_by, last_modified_by,
                   deleted_at IS NOT NULL AS deleted
            FROM analytics.events WHERE template_uid = :template
            ORDER BY submission_uid, event_id""", serials));
        dump.put("tall_canonical", rows("""
            SELECT instance_key, activity_uid, assignment_uid, org_unit_uid, team_uid,
                   canonical_element_id::text AS canonical_element_id, submission_id, submission_uid,
                   submission_serial_number::text AS submission_serial_number, template_uid, template_version_uid,
                   element_path, repeat_instance_id, parent_instance_id, repeat_index, value_text, value_bool,
                   value_number::text AS value_number, value_json::text AS value_json, value_ref_type, value_ref_uid,
                   submission_creation_time::text AS submission_creation_time, start_time::text AS start_time
            FROM analytics.tall_canonical WHERE template_uid = :template
            ORDER BY submission_uid, instance_key, element_path""", serials));
        return new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValueAsString(dump) + "\n";
    }

    private List<Map<String, Object>> rows(String sql, Map<String, String> serials) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> row : jdbc.queryForList(sql, Map.of("template", journal.uid("form")))) {
            Map<String, Object> named = new LinkedHashMap<>();
            row.forEach((column, value) -> named.put(column, column.startsWith("submission_serial")
                ? serials.getOrDefault(String.valueOf(value), "an unknown serial") : value));
            rows.add(named);
        }
        return rows;
    }
}
