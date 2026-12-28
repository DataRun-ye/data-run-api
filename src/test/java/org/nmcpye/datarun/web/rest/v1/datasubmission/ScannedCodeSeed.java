package org.nmcpye.datarun.web.rest.v1.datasubmission;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.nmcpye.datarun.security.jwt.JwtAuthenticationTestUtils;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The scanned-code upload tests' data: a receipt form with a scanned field outside any repeat, for logistic units only,
 * and one in the repeated section {@code rows}, for the product {@code 06973325391877}, filling the row's quantity;
 * the admin's assignment; and submissions stored as servers before the scanned-code release left them. Ids and names
 * are invented; the codes are the real labels'. Every insert tolerates a second run, so test classes share it.
 */
final class ScannedCodeSeed {

    static final ObjectMapper JSON = new ObjectMapper();
    static final String FORM = "scFormUpld1";
    /** The admin's assignment; its team may only add submissions. */
    static final String ASSIGNMENT = "scAssign001";
    static final String NET = "(01)06973325391877(10)YE522545(11)251200(21)032561AD7";
    static final String BALE = "(00)069733253918768274(02)06973325391877(10)YE522545(11)251200(37)50";
    static final String SSCC = "(00)069733253918768274";
    /** What a GS1-128 bale label gives a camera, as apps before the scanned-code release stored it. */
    static final String RAW_SSCC = "]C100069733253918768274";
    /** What a GS1 DataMatrix net label gives a camera, as apps before the scanned-code release stored it. */
    static final String RAW_NET = "\u001d01069733253918771125120010YE522545\u001d21032561AD7";

    private final NamedParameterJdbcTemplate jdbc;
    private final PlatformTransactionManager transactionManager;

    ScannedCodeSeed(NamedParameterJdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transactionManager = transactionManager;
    }

    /** Seeds the campaign and publishes the form once; the version's uid. */
    String seed(MockMvc mvc, String jwtKey) throws Exception {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            update("""
                INSERT INTO project (id, name, created_by) VALUES ('sc-project', 'sc project', 'sc-test')
                ON CONFLICT DO NOTHING""");
            update("""
                INSERT INTO activity (id, uid, name, project_id, disabled, created_by)
                VALUES ('sc-activity', 'scActivity1', 'sc activity', 'sc-project', false, 'sc-test')
                ON CONFLICT DO NOTHING""");
            update("""
                INSERT INTO org_unit (id, uid, code, name, path, parent_id, created_by)
                VALUES ('sc-ou', 'scOrgUnit01', 'SCOU', 'sc org unit', ',scOrgUnit01', null, 'sc-test')
                ON CONFLICT DO NOTHING""");
            update("""
                INSERT INTO team (id, uid, code, name, activity_id, disabled, form_permissions, created_by)
                VALUES ('sc-team', 'scTeam00001', 'SCT', 'sc team', 'sc-activity', false,
                        '[{"form":"scFormUpld1","permissions":["ADD_SUBMISSIONS"]}]', 'sc-test')
                ON CONFLICT DO NOTHING""");
            update("""
                INSERT INTO assignment (id, uid, team_id, activity_id, org_unit_id, forms, deleted, created_by)
                VALUES ('sc-assignment', 'scAssign001', 'sc-team', 'sc-activity', 'sc-ou', '["scFormUpld1"]', false,
                        'sc-test')
                ON CONFLICT DO NOTHING""");
            dataElement("scDeUpHead1", "sc_upload_delivery", "ScannedCode");
            dataElement("scDeUpCode1", "sc_upload_code", "ScannedCode");
            dataElement("scDeUpQty01", "sc_upload_quantity", "Integer");
        });
        Integer published = jdbc.queryForObject("SELECT count(*) FROM data_template_version WHERE template_uid = :form",
            Map.of("form", FORM), Integer.class);
        if (published == null || published == 0) {
            MvcResult result = mvc.perform(post("/api/v1/dataFormTemplates")
                    .header("Authorization", token(jwtKey, "admin"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"uid": "scFormUpld1", "name": "sc receipt upload", "deleted": false,
                         "fields": [
                           {"id": "scDeUpHead1", "parent": "main", "type": "ScannedCode",
                            "scan": {"accepts": ["LOGISTIC_UNIT"]}},
                           {"id": "scDeUpCode1", "parent": "rows", "type": "ScannedCode",
                            "scan": {"gtins": ["06973325391877"], "fills": {"count": "sc_upload_quantity"}}},
                           {"id": "scDeUpQty01", "parent": "rows", "type": "Integer"}],
                         "sections": [{"name": "main"}, {"name": "rows", "parent": "main", "repeatable": true}]}"""))
                .andReturn();
            assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        }
        return jdbc.queryForObject("SELECT uid FROM data_template_version WHERE template_uid = :form",
            Map.of("form", FORM), String.class);
    }

    /** A real access token: the server loads the user, its teams and its grants from the database. */
    static String token(String jwtKey, String login) {
        return "Bearer " + JwtAuthenticationTestUtils.createValidTokenForUser(jwtKey, login);
    }

    /**
     * An upload item as phones send it, with the delivery's code in the header and one row per row code, each with a
     * quantity of 1 and no row id.
     */
    static String item(String uid, String formVersion, String assignment, String delivery, String... rowCodes) {
        return """
            {"uid": "%s", "form": "%s", "formVersion": "%s", "assignment": "%s", "deleted": false,
             "startEntryTime": "2026-12-28T05:00:00.000Z", "finishedEntryTime": "2026-12-28T05:10:00.000Z",
             "formData": %s}"""
            .formatted(uid, FORM, formVersion, assignment, document(delivery, rowCodes));
    }

    /** Form data with the delivery's code in the header and one row per row code, each with a quantity of 1. */
    static String document(String delivery, String... rowCodes) {
        StringBuilder rows = new StringBuilder();
        for (String code : rowCodes) {
            rows.append(rows.isEmpty() ? "" : ",").append("{\"sc_upload_code\": %s, \"sc_upload_quantity\": 1}"
                .formatted(json(code)));
        }
        return "{\"main\": {\"sc_upload_delivery\": %s, \"rows\": [%s]}}".formatted(json(delivery), rows);
    }

    /**
     * A submission stored before this release, made by {@code creatorLogin}: its row, and the baseline that records it,
     * as the journal's first run left every such submission. Its document may hold raw codes, as apps before the
     * scanned-code release stored them.
     */
    void storedBefore(String uid, String creatorLogin, String assignment, String formVersion, String document) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.update("""
                    INSERT INTO data_submission (id, uid, template_uid, template_version_uid, template_version_no,
                                                 assignment_uid, activity_uid, team_uid, team_code, org_unit_uid,
                                                 org_unit_code, org_unit_name, form_data, lock_version, deleted,
                                                 created_by, created_date, last_modified_by, last_modified_date)
                    SELECT :id, :uid, v.template_uid, v.uid, v.version_number, a.uid, act.uid, t.uid, t.code, o.uid,
                           o.code, o.name, CAST(:document AS jsonb), 3, false,
                           :creator, timezone('UTC', now()), :creator, timezone('UTC', now())
                    FROM assignment a
                    JOIN team t ON t.id = a.team_id
                    JOIN org_unit o ON o.id = a.org_unit_id
                    JOIN activity act ON act.id = a.activity_id
                    JOIN data_template_version v ON v.uid = :formVersion
                    WHERE a.uid = :assignment""",
                new MapSqlParameterSource("id", ("01HSCSTORED" + uid + "000000000000000").substring(0, 26))
                    .addValue("uid", uid).addValue("creator", creatorLogin).addValue("assignment", assignment)
                    .addValue("formVersion", formVersion).addValue("document", document));
            jdbc.update("""
                    INSERT INTO journal.submission_revision (submission_id, version, kind, command, actor_system,
                                                     form_data, metadata)
                    SELECT s.id, s.lock_version, 'BASELINE', 'MIGRATION', 'MIGRATION', s.form_data,
                           journal.submission_revision_metadata(s)
                    FROM data_submission s WHERE s.uid = :uid""",
                Map.of("uid", uid));
        });
    }

    /** The submission's value at {@code path}, a Postgres text-array path such as {@code {main,rows,0,sc_upload_code}}. */
    String storedValue(String uid, String path) {
        return jdbc.queryForObject("SELECT form_data #>> CAST(:path AS text[]) FROM data_submission WHERE uid = :uid",
            Map.of("uid", uid, "path", path), String.class);
    }

    int stored(String uid) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM data_submission WHERE uid = :uid",
            Map.of("uid", uid), Integer.class);
        return count == null ? 0 : count;
    }

    private static String json(String value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private void dataElement(String uid, String name, String type) {
        jdbc.update("""
                INSERT INTO data_element (id, uid, code, name, type, created_by)
                VALUES (:id, :uid, :uid, :name, :type, 'sc-test')
                ON CONFLICT DO NOTHING""",
            Map.of("id", "sc-de-" + uid, "uid", uid, "name", name, "type", type));
    }

    private void update(String sql) {
        jdbc.update(sql, Map.of());
    }
}
