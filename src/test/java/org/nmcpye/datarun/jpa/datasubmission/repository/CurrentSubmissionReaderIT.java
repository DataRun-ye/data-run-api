package org.nmcpye.datarun.jpa.datasubmission.repository;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.IntegrationTest;
import org.nmcpye.datarun.jpa.datasubmission.DataSubmission;
import org.nmcpye.datarun.jpa.datasubmission.repository.CurrentSubmissionReader.CurrentSubmission;
import org.nmcpye.datarun.jpa.datasubmission.revision.JournalFixture;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What the old analytics read of a submission through their adapter ({@link CurrentSubmissionReader}), which reads
 * the journal's API, is what they read from its entity while the row is written with each revision: every value the
 * old ETL reads, the document's nodes included, number types and all, on submissions written as the application and
 * the baseline write them, whose uids name their rows. Two values are not read from the row by design: the last
 * modifier's login, the login of the user the head credits its change to, and the team, the assignment's (A3).
 */
@IntegrationTest
class CurrentSubmissionReaderIT {

    /** Documents whose reading could differ: decimals, exponents, big and negative numbers, nulls, text, nesting. */
    private static final List<String> DOCUMENTS = List.of(
        "{\"main\": {\"name\": \"first\", \"count\": 1}, \"rows\": [{\"_id\": \"r1\", \"item\": \"a\"}]}",
        "{\"n\": 2.50, \"m\": 1.0, \"e\": 1e3, \"f\": 0.1, \"neg\": -0.0, \"big\": 12345678901234567890,"
            + " \"long\": 9007199254740993, \"dec\": 12345678901234567890.123, \"tiny\": 1e-7}",
        "{\"main\": {\"none\": null, \"t\": true, \"f\": false, \"empty\": {}, \"list\": [],"
            + " \"arabic\": \"قرية\", \"nested\": [[1, 2.5], {\"x\": [null]}]}}",
        "{}");

    @Autowired
    private CurrentSubmissionReader reader;

    @Autowired
    private DataSubmissionRepository repository;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate tx;
    private JournalFixture fixture;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        fixture = new JournalFixture(jdbc, transactionManager, "CUR");
        fixture.purge();
        fixture.seed("actor", "admin", "submitter");
    }

    @AfterEach
    void tearDown() {
        fixture.purge();
    }

    @Test
    void theCurrentStateIsWhatTheEntityHoldsForEveryKindOfHeadAndDocument() {
        int n = 0;
        for (String document : DOCUMENTS) {
            String created = "cre" + n;
            create(created, document);
            String updated = "upd" + n;
            create(updated, "{\"before\": 1}");
            fixture.change(fixture.submissionId(updated), """
                    form_data = CAST(:document AS jsonb), assignment_uid = :assignment, team_uid = :team,
                    org_unit_uid = :orgUnit, status = 'DONE', last_modified_by = 'other-login'""",
                Map.of("document", document, "assignment", fixture.uid("assign2"), "team", fixture.uid("team2"),
                    "orgUnit", fixture.uid("ou2")), true);
            fixture.legacyItem(fixture.submissionId(updated), "UPDATE", "UPLOAD", "actor", null, null);
            String deleted = "del" + n;
            create(deleted, document);
            fixture.change(fixture.submissionId(deleted), "deleted = true, deleted_at = timezone('UTC', now())",
                Map.of(), true);
            fixture.legacyItem(fixture.submissionId(deleted), "DELETE", "UPLOAD", "actor", null, null);
            String baseline = "bas" + n;
            fixture.row(baseline, document);
            fixture.baseline(fixture.submissionId(baseline), "MIGRATION");
            for (String name : List.of(created, updated, deleted, baseline)) {
                assertSameAsTheEntity(fixture.clientUid(name));
            }
            n++;
        }
    }

    /** No pinned version, no entry time, no status, a null document: absent values stay absent. */
    @Test
    void absentValuesStayAbsent() {
        String id = fixture.row("absent", "{}");
        fixture.change(id, "template_version_uid = NULL, start_entry_time = NULL, form_data = NULL, status = NULL",
            Map.of(), false);
        fixture.legacyItem(id, "CREATE", "UPLOAD", "actor", null, null);

        CurrentSubmission current = assertSameAsTheEntity(fixture.clientUid("absent"));

        assertThat(current.formVersion()).isNull();
        assertThat(current.formData()).isNull();
        assertThat(current.status()).isNull();
        assertThat(current.startEntryTime()).isNull();
    }

    /**
     * The last modifier's login is the login, read by id from the accounts when it is read, of the user the head
     * credits its change to, whatever the row's own column says: the uploader of a plain upload; the uploader, not the
     * admin, of a held release, which records the admin as actor and the uploader as on-behalf-of; none for a baseline,
     * which names no user, and never the creator in its place, though its row names a modifier other than the creator.
     */
    @Test
    void theLastModifierIsTheUserTheHeadCreditsItsChangeTo() {
        create("uploaded", "{}");
        String released = fixture.row("released", "{}");
        fixture.legacyItem(released, "CREATE", "HELD_RELEASE", "admin", "submitter", "a note");
        String changed = fixture.row("changed", "{}");
        fixture.legacyItem(changed, "CREATE", "UPLOAD", "actor", null, null);
        fixture.change(changed, "form_data = '{\"v\": 1}'::jsonb", Map.of(), true);
        fixture.legacyItem(changed, "UPDATE", "UPLOAD", "submitter", null, null);
        String baseline = fixture.row("baseline", "{}");
        fixture.baseline(baseline, "MIGRATION");
        fixture.change(baseline, "last_modified_by = 'someone-else'", Map.of(), false);
        fixture.change(fixture.submissionId("uploaded"), "last_modified_by = 'someone-else'", Map.of(), false);

        assertThat(lastModifiedBy("uploaded")).as("the uploader, not the row's column")
            .isEqualTo(fixture.login("actor"));
        assertThat(lastModifiedBy("released")).as("the uploader, not the admin").isEqualTo(fixture.login("submitter"));
        assertThat(lastModifiedBy("changed")).as("the head's change's user").isEqualTo(fixture.login("submitter"));
        assertThat(lastModifiedBy("baseline")).as("a baseline names no user, and the creator is not one").isNull();

        tx.executeWithoutResult(s -> jdbc.update("UPDATE app_user SET login = 'cur-renamed' WHERE id = :id",
            Map.of("id", fixture.id("actor"))));
        assertThat(lastModifiedBy("uploaded")).as("the user's login when it is read").isEqualTo("cur-renamed");
    }

    /**
     * The team is the assignment's (decision A3), whatever team the row copied: a used assignment keeps its team
     * (E1124), so the two agree on every row written since; the staging count of rows where they differ is in
     * {@code scripts/ops/old-analytics-journal-reads.sql}.
     */
    @Test
    void theTeamIsTheAssignmentsTeam() {
        String id = fixture.row("teamCopy", "{}");
        fixture.change(id, "team_uid = :team", Map.of("team", fixture.uid("team2")), false);
        fixture.legacyItem(id, "CREATE", "UPLOAD", "actor", null, null);

        CurrentSubmission current = read(fixture.clientUid("teamCopy")).orElseThrow();

        assertThat(current.team()).isEqualTo(fixture.uid("team"));
        assertThat(current.assignment()).isEqualTo(fixture.uid("assign"));
    }

    /** A stored uid that names no row reads as none: the journal turns it into no id. Counted on staging likewise. */
    @Test
    void aStoredUidThatNamesNoRowReadsAsNone() {
        String id = fixture.row("dangling", "{}");
        fixture.change(id, "assignment_uid = 'curNoAssig1', activity_uid = 'curNoActiv1'", Map.of(), false);
        fixture.legacyItem(id, "CREATE", "UPLOAD", "actor", null, null);

        CurrentSubmission current = read(fixture.clientUid("dangling")).orElseThrow();

        assertThat(current.assignment()).isNull();
        assertThat(current.team()).isNull();
        assertThat(current.activity()).isNull();
        assertThat(current.orgUnit()).isEqualTo(fixture.uid("ou"));
    }

    /** A uid no submission is stored by reads nothing: the old ETL records such a row as removed. */
    @Test
    void aUidNoSubmissionIsStoredByReadsNothing() {
        assertThat(read("curNoSuch01")).isEmpty();
    }

    /**
     * A stored submission the journal holds no accepted revision of fails the read, an integrity error: only SQL
     * outside the application can leave one, since every stored submission has a baseline or a revision and the journal
     * refuses deletes. An item of another type, as the lifecycle move will append, is not an accepted revision.
     */
    @Test
    void aStoredSubmissionWithoutAnAcceptedRevisionFailsTheRead() {
        fixture.row("noItem", "{}");
        String held = fixture.row("onlyHeld", "{}");
        fixture.item(held, "HOLD", 1, "UPLOAD", "submitter", "{\"input\": {}}", "{}");

        for (String name : List.of("noItem", "onlyHeld")) {
            assertThatThrownBy(() -> read(fixture.clientUid(name))).as(name)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("is stored, but its journal holds no accepted revision");
        }
    }

    /**
     * The staging counts ({@code scripts/ops/old-analytics-journal-reads.sql}) count exactly the submissions whose old
     * analytics' reads differ from their row, each by its cause: here each cause once, beside one that reads as its
     * row. The counts are taken before and after, since other tests' submissions share the database.
     */
    @Test
    void theStagingCountsCountWhatTheAdapterReadsDifferently() throws java.io.IOException {
        Map<String, Long> before = stagingCounts();
        Map<String, String> causes = new java.util.LinkedHashMap<>();
        causes.put("fine", null);
        causes.put("noForm", "template_uid = 'curNoForm01'");
        causes.put("noVersion", "template_version_uid = 'curNoVers01'");
        causes.put("noAssign", "assignment_uid = 'curNoAssig1'");
        causes.put("noActivity", "activity_uid = 'curNoActiv1'");
        causes.put("noOrgUnit", "org_unit_uid = 'curNoOrgUn1'");
        causes.put("teamDiffers", "team_uid = '" + fixture.uid("team2") + "'");
        causes.put("noStart", "start_entry_time = NULL");
        causes.put("otherLogin", "created_by = 'someone-else'");
        causes.forEach((name, cause) -> {
            String id = fixture.row(name, "{}");
            if (!name.equals("noStart") && !name.equals("noForm") && !name.equals("noVersion")
                && !name.equals("noAssign") && !name.equals("noActivity") && !name.equals("noOrgUnit")
                && !name.equals("teamDiffers")) {
                fixture.change(id, "created_by_user_id = :u, created_by = :login",
                    Map.of("u", fixture.id("actor"), "login", fixture.login("actor")), false);
            }
            if (cause != null) {
                fixture.change(id, cause, Map.of(), false);
            }
            fixture.legacyItem(id, "CREATE", "UPLOAD", "actor", null, null);
        });

        Map<String, Long> after = stagingCounts();
        Map<String, Long> added = new java.util.TreeMap<>();
        after.forEach((key, n) -> added.put(key, n - before.getOrDefault(key, 0L)));

        assertThat(added).isEqualTo(new java.util.TreeMap<>(Map.ofEntries(
            Map.entry("e1", 1L), Map.entry("e2", 1L), Map.entry("e3", 1L), Map.entry("e4", 1L), Map.entry("e5", 1L),
            Map.entry("e6", 1L), Map.entry("r1", 7L), Map.entry("r2", 1L), Map.entry("r3", 1L), Map.entry("r4", 0L),
            Map.entry("total", 9L))));
        CurrentSubmission fine = read(fixture.clientUid("fine")).orElseThrow();
        DataSubmission entity = tx.execute(status -> repository.findByUid(fixture.clientUid("fine"))).orElseThrow();
        assertThat(List.of(fine.form(), fine.formVersion(), fine.assignment(), fine.activity(), fine.orgUnit(),
            fine.team())).as("a submission no line counts reads as its row")
            .isEqualTo(List.of(entity.getForm(), entity.getFormVersion(), entity.getAssignment(), entity.getActivity(),
                entity.getOrgUnit(), entity.getTeam()));
        assertThat(read(fixture.clientUid("noForm")).orElseThrow().form()).isNull();
        assertThat(read(fixture.clientUid("noVersion")).orElseThrow().formVersion()).isNull();
        assertThat(read(fixture.clientUid("noAssign")).orElseThrow().team()).isNull();
        assertThat(read(fixture.clientUid("teamDiffers")).orElseThrow().team()).isEqualTo(fixture.uid("team"));
    }

    private Map<String, Long> stagingCounts() throws java.io.IOException {
        String sql = java.nio.file.Files.readString(
            java.nio.file.Path.of("scripts", "ops", "old-analytics-journal-reads.sql"));
        Map<String, Long> counts = new java.util.TreeMap<>();
        tx.executeWithoutResult(status -> jdbc.getJdbcTemplate().query(sql, rs -> {
            counts.put(rs.getString("key"), rs.getLong("n"));
        }));
        return counts;
    }

    // ---------------------------------------------------------------- the comparison

    private Optional<CurrentSubmission> read(String uid) {
        return tx.execute(status -> reader.byUid(uid));
    }

    private String lastModifiedBy(String name) {
        return read(fixture.clientUid(name)).orElseThrow().lastModifiedBy();
    }

    private void create(String name, String document) {
        fixture.legacyItem(fixture.row(name, document), "CREATE", "UPLOAD", "actor", null, null);
    }

    private CurrentSubmission assertSameAsTheEntity(String uid) {
        CurrentSubmission current = read(uid).orElseThrow();
        DataSubmission entity = tx.execute(status -> repository.findByUid(uid)).orElseThrow();

        assertThat(current.id()).as(uid).isEqualTo(entity.getId());
        assertThat(current.uid()).as(uid).isEqualTo(entity.getUid());
        assertThat(current.serialNumber()).as(uid).isEqualTo(entity.getSerialNumber());
        assertThat(current.form()).as(uid).isEqualTo(entity.getForm());
        assertThat(current.formVersion()).as(uid).isEqualTo(entity.getFormVersion());
        assertThat(current.assignment()).as(uid).isEqualTo(entity.getAssignment());
        assertThat(current.activity()).as(uid).isEqualTo(entity.getActivity());
        assertThat(current.team()).as(uid).isEqualTo(entity.getTeam());
        assertThat(current.orgUnit()).as(uid).isEqualTo(entity.getOrgUnit());
        assertThat(current.status()).as(uid).isEqualTo(entity.getStatus());
        assertThat(current.deleted()).as(uid).isEqualTo(Boolean.TRUE.equals(entity.getDeleted()));
        assertThat(current.version()).as(uid).isEqualTo(entity.getLockVersion());
        assertThat(current.createdBy()).as(uid).isEqualTo(entity.getCreatedBy());
        assertThat(current.createdDate()).as(uid).isEqualTo(entity.getCreatedDate());
        assertThat(current.startEntryTime()).as(uid).isEqualTo(entity.getStartEntryTime());
        assertThat(current.formData()).as(uid).isEqualTo(entity.getFormData());
        assertSameNodes(uid, current.formData(), entity.getFormData());
        return current;
    }

    /** Equal trees whose nodes are also of the same classes: a decimal read as a double on both sides. */
    private static void assertSameNodes(String where, JsonNode current, JsonNode entity) {
        if (current == null || entity == null) {
            assertThat(current).as(where).isEqualTo(entity);
            return;
        }
        assertThat(current.getClass()).as(where).isEqualTo(entity.getClass());
        if (current.isObject()) {
            assertThat(current.properties().stream().map(Map.Entry::getKey).toList()).as(where)
                .isEqualTo(entity.properties().stream().map(Map.Entry::getKey).toList());
            current.properties().forEach(field ->
                assertSameNodes(where + "." + field.getKey(), field.getValue(), entity.get(field.getKey())));
        } else if (current.isArray()) {
            assertThat(current.size()).as(where).isEqualTo(entity.size());
            Iterator<JsonNode> others = entity.elements();
            int i = 0;
            for (JsonNode element : current) {
                assertSameNodes(where + "[" + i++ + "]", element, others.next());
            }
        }
    }
}
