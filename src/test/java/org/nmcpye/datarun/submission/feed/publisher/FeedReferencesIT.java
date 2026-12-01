package org.nmcpye.datarun.submission.feed.publisher;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.etl.orchestrator.EtlOrchestrator;
import org.nmcpye.datarun.submission.feed.publisher.FeedFixture.Ids;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reference values published as ids (contract 4, revised 2026-11-27), through the live publication: a single-select by
 * code, from another version's option set when the pinned version's lacks it; a multi-select stored as translated
 * labels and codes; a team, an org unit and a list entry each stored by uid and by id, an activity by uid, a user by
 * login in other case; an entity, always kept apart; and what names nothing, kept whole in the container's unresolved
 * values and counted as a normalization flag. A form of its own, with option sets, created once; ids, codes, labels and
 * values are invented.
 */
@FeedPublisherIntegrationTest
class FeedReferencesIT {

    private static final String FORM_UID = "fpRefForm01";
    private static final String FORM_ID = "01FDREFFORM000000000000001";
    private static final String VERSION_2_UID = "fpRefVer002";
    private static final String CHOICE = "01FDREFDE00000000000000001";
    private static final String CHOICES = "01FDREFDE00000000000000002";
    private static final String TEAM = "01FDREFDE00000000000000003";
    private static final String PLACE = "01FDREFDE00000000000000004";
    private static final String ENTRY = "01FDREFDE00000000000000005";
    private static final String ROW_CHOICE = "01FDREFDE00000000000000006";
    private static final String ACTIVITY = "01FDREFDE00000000000000007";
    private static final String USER = "01FDREFDE00000000000000008";
    private static final String ENTITY = "01FDREFDE00000000000000009";

    @Autowired
    private EtlOrchestrator orchestrator;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Value("${spring.datasource.url}")
    private String url;

    @Value("${spring.datasource.username}")
    private String username;

    @Value("${spring.datasource.password}")
    private String password;

    private final ObjectMapper json = new ObjectMapper();

    private FeedFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new FeedFixture(jdbc, transactionManager, url, username, password);
        fixture.ensureConfiguration();
        fixture.clean();
        ensureReferencesForm();
    }

    @AfterEach
    void tearDown() {
        fixture.clean();
    }

    /**
     * The form: version 1 places the single-select with one option set, version 2 with another; version 2 adds a
     * multi-select with translated labels, a team, an org unit, a list entry, and a single-select in a repeating
     * section. Version 1 also names the username field {@code fp_ref_user_old}, version 2 {@code fp_ref_user}. Also one
     * list entry in the fixture's org unit.
     */
    private void ensureReferencesForm() {
        Integer present = jdbc.queryForObject("SELECT count(*) FROM data_template WHERE uid = :uid",
            Map.of("uid", FORM_UID), Integer.class);
        if (present != null && present > 0) {
            return;
        }
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            String[][] elements = {
                {CHOICE, "fpRefDe0001", "fp_ref_choice", "SelectOne"},
                {CHOICES, "fpRefDe0002", "fp_ref_choices", "SelectMulti"},
                {TEAM, "fpRefDe0003", "fp_ref_team", "Team"},
                {PLACE, "fpRefDe0004", "fp_ref_place", "OrganisationUnit"},
                {ENTRY, "fpRefDe0005", "fp_ref_entry", "Reference"},
                {ROW_CHOICE, "fpRefDe0006", "fp_ref_row_choice", "SelectOne"},
                {ACTIVITY, "fpRefDe0007", "fp_ref_activity", "Activity"},
                {USER, "fpRefDe0008", "fp_ref_user", "Username"},
                {ENTITY, "fpRefDe0009", "fp_ref_entity", "Entity"}};
            for (String[] element : elements) {
                jdbc.update("""
                        INSERT INTO data_element (id, uid, code, name, type, created_by)
                        VALUES (:id, :uid, :uid, :name, :type, 'fp-test')""",
                    Map.of("id", element[0], "uid", element[1], "name", element[2], "type", element[3]));
            }
            update("""
                INSERT INTO option_set (id, uid, code, name, created_by)
                VALUES ('01FDREFOS00000000000000001', 'fpRefOsNew1', 'fpRefOsNew1', 'fp ref new', 'fp-test'),
                       ('01FDREFOS00000000000000002', 'fpRefOsOld1', 'fpRefOsOld1', 'fp ref old', 'fp-test'),
                       ('01FDREFOS00000000000000003', 'fpRefOsMul1', 'fpRefOsMul1', 'fp ref multi', 'fp-test')""");
            update("""
                INSERT INTO option_value (id, uid, code, name, translations, option_set_id, created_by)
                VALUES ('fp-opt-a', 'fpRefOvA001', 'a', 'A', '[{"locale": "en", "property": "NAME", "value": "Apple"}]',
                        '01FDREFOS00000000000000001', 'fp-test'),
                       ('fp-opt-x', 'fpRefOvX001', 'x', 'X', NULL, '01FDREFOS00000000000000002', 'fp-test'),
                       ('fp-opt-m1', 'fpRefOvM001', 'm1', 'M1',
                        '[{"locale": "en", "property": "NAME", "value": "Alpha"},
                          {"locale": "ar", "property": "NAME", "value": "ألفا"}]',
                        '01FDREFOS00000000000000003', 'fp-test'),
                       ('fp-opt-m2', 'fpRefOvM002', 'm2', 'M2',
                        '[{"locale": "en", "property": "NAME", "value": "Beta"},
                          {"locale": "en", "property": "DESCRIPTION", "value": "the second choice"}]',
                        '01FDREFOS00000000000000003', 'fp-test'),
                       ('fp-opt-m3', 'fpRefOvM003', 'm3', 'Gamma', NULL, '01FDREFOS00000000000000003', 'fp-test')""");
            update("""
                INSERT INTO reference_entry (id, uid, display_name, org_unit_id, created_by)
                VALUES ('fp-entry-1', 'fpEntry0001', 'an invented household', 'fp-org-unit', 'fp-test')""");
            update("""
                INSERT INTO data_template (id, uid, code, name, version_uid, version_number, created_by)
                VALUES ('01FDREFFORM000000000000001', 'fpRefForm01', 'fpRefForm01', 'fp references form',
                        'fpRefVer002', 2, 'fp-test')""");
            version("01FDREFFORMVER000000000001", "fpRefVer001", 1, """
                [{"id": "main", "name": "main", "path": "main", "repeatable": false}]""", """
                [{"id": "fpRefDe0001", "name": "fp_ref_choice", "path": "main.fpRefDe0001", "type": "SelectOne",
                  "optionSet": "fpRefOsOld1"},
                 {"id": "fpRefDe0008", "name": "fp_ref_user_old", "path": "main.fpRefDe0008", "type": "Username"}]""");
            version("01FDREFFORMVER000000000002", "fpRefVer002", 2, """
                [{"id": "main", "name": "main", "path": "main", "repeatable": false},
                 {"id": "rows", "name": "rows", "path": "main.rows", "parent": "main", "repeatable": true}]""", """
                [{"id": "fpRefDe0001", "name": "fp_ref_choice", "path": "main.fpRefDe0001", "type": "SelectOne",
                  "optionSet": "fpRefOsNew1"},
                 {"id": "fpRefDe0002", "name": "fp_ref_choices", "path": "main.fpRefDe0002", "type": "SelectMulti",
                  "optionSet": "fpRefOsMul1"},
                 {"id": "fpRefDe0003", "name": "fp_ref_team", "path": "main.fpRefDe0003", "type": "Team"},
                 {"id": "fpRefDe0004", "name": "fp_ref_place", "path": "main.fpRefDe0004",
                  "type": "OrganisationUnit"},
                 {"id": "fpRefDe0005", "name": "fp_ref_entry", "path": "main.fpRefDe0005", "type": "Reference"},
                 {"id": "fpRefDe0006", "name": "fp_ref_row_choice", "path": "main.rows.fpRefDe0006",
                  "type": "SelectOne", "optionSet": "fpRefOsNew1"},
                 {"id": "fpRefDe0007", "name": "fp_ref_activity", "path": "main.fpRefDe0007", "type": "Activity"},
                 {"id": "fpRefDe0008", "name": "fp_ref_user", "path": "main.fpRefDe0008", "type": "Username"},
                 {"id": "fpRefDe0009", "name": "fp_ref_entity", "path": "main.fpRefDe0009", "type": "Entity"}]""");
        });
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

    private void drain() {
        while (orchestrator.runOnce("feed-test", 50).claimed() > 0) {
            // the feed publishes every change
        }
    }

    private JsonNode parse(Object text) {
        try {
            return text == null ? null : json.readTree((String) text);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    /** The submission's count of REFERENCE_UNRESOLVED; 0 when it has no flag row, which only flagged ones have. */
    private long flagged(Ids submission) {
        return fixture.count("""
            SELECT coalesce((SELECT (flags ->> 'REFERENCE_UNRESOLVED')::bigint FROM feed_ops.normalization_flags
                             WHERE submission_id = :id), 0)""", Map.of("id", submission.id()));
    }

    @Test
    void referenceValuesArePublishedAsIdsAndWhatNamesNothingIsKeptWholeApart() {
        Ids submission = FeedFixture.nextIds();
        fixture.createOfForm(submission, FORM_UID, VERSION_2_UID, """
            {"main": {"fp_ref_choice": "x", "fp_ref_choices": ["Alpha", "m2", "nothing"],
                      "fp_ref_team": "fpTeam00001", "fp_ref_place": "fp-org-unit", "fp_ref_entry": "fpEntry0001",
                      "rows": [{"_id": "r1", "fp_ref_row_choice": "zzz"},
                               {"_id": "r2", "fp_ref_row_choice": "a"}]}}""");

        drain();

        Map<String, Object> record = fixture.record(submission);
        assertThat(parse(record.get("field_values"))).isEqualTo(parse("""
            {"%s": "fp-opt-x", "%s": ["fp-opt-m1", "fp-opt-m2"], "%s": "fp-team", "%s": "fp-org-unit",
             "%s": "fp-entry-1"}""".formatted(CHOICE, CHOICES, TEAM, PLACE, ENTRY)));
        assertThat(parse(record.get("unresolved_values"))).as("the multi-select's element that names nothing")
            .isEqualTo(parse("{\"%s\": [\"nothing\"]}".formatted(CHOICES)));
        List<Map<String, Object>> rows = fixture.rows(submission);
        assertThat(rows).extracting(row -> row.get("id")).containsExactly("r1", "r2");
        assertThat(parse(rows.get(0).get("field_values"))).isEqualTo(parse("{}"));
        assertThat(parse(rows.get(0).get("unresolved_values")))
            .isEqualTo(parse("{\"%s\": \"zzz\"}".formatted(ROW_CHOICE)));
        assertThat(parse(rows.get(1).get("field_values")))
            .isEqualTo(parse("{\"%s\": \"fp-opt-a\"}".formatted(ROW_CHOICE)));
        assertThat(rows.get(1).get("unresolved_values")).isNull();
        assertThat(flagged(submission)).as("one value kept apart in the record, one in a row").isEqualTo(2);
    }

    /**
     * An activity by uid and a user by login in other case, as the login rule finds it, are published as ids, never
     * as login text; an entity, which has no target, is kept apart; a login matching no user is kept apart as a marker,
     * never as its text.
     */
    @Test
    void anActivityAndAUserArePublishedAsIdsAndAnEntityIsKeptApart() {
        Ids known = FeedFixture.nextIds();
        fixture.createOfForm(known, FORM_UID, VERSION_2_UID, """
            {"main": {"fp_ref_activity": "fpActivity1", "fp_ref_user": "FP-ACTOR", "fp_ref_entity": "an entity"}}""");
        Ids unknown = FeedFixture.nextIds();
        fixture.createOfForm(unknown, FORM_UID, VERSION_2_UID, """
            {"main": {"fp_ref_user": "nobody-here"}}""");

        drain();

        Map<String, Object> record = fixture.record(known);
        assertThat(parse(record.get("field_values")))
            .isEqualTo(parse("{\"%s\": \"fp-activity\", \"%s\": \"fp-actor\"}".formatted(ACTIVITY, USER)));
        assertThat(parse(record.get("unresolved_values")))
            .isEqualTo(parse("{\"%s\": \"an entity\"}".formatted(ENTITY)));
        assertThat(flagged(known)).isEqualTo(1);
        Map<String, Object> unresolved = fixture.record(unknown);
        assertThat(parse(unresolved.get("field_values"))).isEqualTo(parse("{}"));
        assertThat(parse(unresolved.get("unresolved_values")))
            .isEqualTo(parse("{\"%s\": \"LOGIN_WITHHELD\"}".formatted(USER)));
        assertThat(String.valueOf(unresolved.get("field_values")) + unresolved.get("unresolved_values"))
            .as("no column holds the login").doesNotContain("nobody-here");
        assertThat(flagged(unknown)).isEqualTo(1);
    }

    /** A multi-select element that is an option's own name, which no translation holds, names that option. */
    @Test
    void aMultiSelectElementThatIsAnOptionsPlainNameNamesIt() {
        Ids submission = FeedFixture.nextIds();
        fixture.createOfForm(submission, FORM_UID, VERSION_2_UID, """
            {"main": {"fp_ref_choices": [" gamma", "m1"]}}""");

        drain();

        Map<String, Object> record = fixture.record(submission);
        assertThat(parse(record.get("field_values")))
            .isEqualTo(parse("{\"%s\": [\"fp-opt-m3\", \"fp-opt-m1\"]}".formatted(CHOICES)));
        assertThat(record.get("unresolved_values")).isNull();
    }

    /** A multi-select element that is an option's description, not one of its names, names nothing. */
    @Test
    void aMultiSelectElementThatIsAnOptionsDescriptionIsKeptApart() {
        Ids submission = FeedFixture.nextIds();
        fixture.createOfForm(submission, FORM_UID, VERSION_2_UID, """
            {"main": {"fp_ref_choices": ["beta", "the second choice"]}}""");

        drain();

        Map<String, Object> record = fixture.record(submission);
        assertThat(parse(record.get("field_values"))).isEqualTo(parse("{\"%s\": [\"fp-opt-m2\"]}".formatted(CHOICES)));
        assertThat(parse(record.get("unresolved_values")))
            .isEqualTo(parse("{\"%s\": [\"the second choice\"]}".formatted(CHOICES)));
    }

    /**
     * A username field's second value, stored under the name version 1 gave the field, has no field to key it, so it is
     * unmapped; it is published as the marker, never as its login text.
     */
    @Test
    void aUsernameFieldsSecondValueIsUnmappedAsTheMarker() {
        Ids submission = FeedFixture.nextIds();
        fixture.createOfForm(submission, FORM_UID, VERSION_2_UID, """
            {"main": {"fp_ref_user": "FP-ACTOR", "fp_ref_user_old": "a-second-login"}}""");

        drain();

        Map<String, Object> record = fixture.record(submission);
        assertThat(parse(record.get("field_values"))).isEqualTo(parse("{\"%s\": \"fp-actor\"}".formatted(USER)));
        assertThat(parse(record.get("unmapped_values")))
            .isEqualTo(parse("{\"main.fp_ref_user_old\": \"LOGIN_WITHHELD\"}"));
        assertThat(record.values().toString()).as("no column holds the login").doesNotContain("a-second-login");
        assertThat(flagged(submission)).as("unmapped, not unresolved").isZero();
    }

    /**
     * The other stored form of each: a team by id, an org unit by uid, a list entry by id. Each resolver reads a row by
     * its uid or its id, and both paths carry production's values (D4: 1,136 of the 1,801 team values by id).
     */
    @Test
    void aTeamByIdAnOrgUnitByUidAndAListEntryByIdArePublishedAsIds() {
        Ids submission = FeedFixture.nextIds();
        fixture.createOfForm(submission, FORM_UID, VERSION_2_UID, """
            {"main": {"fp_ref_team": "%s", "fp_ref_place": "%s", "fp_ref_entry": "fp-entry-1"}}"""
            .formatted(FeedFixture.TEAM_ID, FeedFixture.ORG_UNIT_UID));

        drain();

        Map<String, Object> record = fixture.record(submission);
        assertThat(parse(record.get("field_values"))).isEqualTo(parse("""
            {"%s": "%s", "%s": "%s", "%s": "fp-entry-1"}""".formatted(TEAM, FeedFixture.TEAM_ID, PLACE,
            FeedFixture.ORG_UNIT_ID, ENTRY)));
        assertThat(record.get("unresolved_values")).isNull();
        assertThat(flagged(submission)).isZero();
    }

    /** An empty text is no answer: published as no value, neither kept apart nor counted. */
    @Test
    void anEmptyTextIsNoAnswer() {
        Ids submission = FeedFixture.nextIds();
        fixture.createOfForm(submission, FORM_UID, VERSION_2_UID, """
            {"main": {"fp_ref_team": "", "fp_ref_choices": ["", "m2"]}}""");

        drain();

        Map<String, Object> record = fixture.record(submission);
        assertThat(parse(record.get("field_values")))
            .isEqualTo(parse("{\"%s\": [\"fp-opt-m2\"]}".formatted(CHOICES)));
        assertThat(record.get("unresolved_values")).isNull();
        assertThat(flagged(submission)).isZero();
    }

    /** A team value naming no team is not dropped: it is published whole, apart, and the submission still is. */
    @Test
    void aValueNamingNothingIsPublishedApartAndTheSubmissionStillIs() {
        Ids submission = FeedFixture.nextIds();
        fixture.createOfForm(submission, FORM_UID, VERSION_2_UID, """
            {"main": {"fp_ref_team": "noSuchTeam1"}}""");

        drain();

        Map<String, Object> record = fixture.record(submission);
        assertThat(record).containsEntry("version", 0L);
        assertThat(parse(record.get("field_values"))).isEqualTo(parse("{}"));
        assertThat(parse(record.get("unresolved_values")))
            .isEqualTo(parse("{\"%s\": \"noSuchTeam1\"}".formatted(TEAM)));
        assertThat(flagged(submission)).isEqualTo(1);
        assertThat(fixture.pending(submission)).isEmpty();
    }
}
