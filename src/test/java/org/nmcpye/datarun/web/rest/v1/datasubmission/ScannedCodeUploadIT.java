package org.nmcpye.datarun.web.rest.v1.datasubmission;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.nmcpye.datarun.IntegrationTest;
import org.nmcpye.datarun.security.jwt.JwtAuthenticationTestUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Scanned codes through both upload routes: a submission whose codes their fields accept is saved; one holding a code
 * its field refuses is answered E4130 for that item alone, naming the field and its row, and nothing of it is stored.
 * The form has a scanned field outside any repeat, for logistic units only, and one in the repeated section
 * {@code rows}, for the product {@code 06973325391877}. Ids and names are invented; the codes are the real labels'.
 */
@IntegrationTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ScannedCodeUploadIT {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String FORM = "scFormUpld1";
    private static final String ASSIGNMENT = "scAssign001";
    private static final String NET = "(01)06973325391877(10)YE522545(11)251200(21)032561AD7";
    private static final String BALE = "(00)069733253918768274(02)06973325391877(10)YE522545(11)251200(37)50";
    private static final String SSCC = "(00)069733253918768274";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Value("${jhipster.security.authentication.jwt.base64-secret}")
    private String jwtKey;

    private String formVersion;

    @BeforeAll
    void seed() throws Exception {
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
                    .header("Authorization", admin())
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
        formVersion = jdbc.queryForObject("SELECT uid FROM data_template_version WHERE template_uid = :form",
            Map.of("form", FORM), String.class);
    }

    @Test
    void codesTheirFieldsAcceptAreSavedAsSent() throws Exception {
        JsonNode answer = upload(VERSIONED, item("scUpGood001", SSCC, NET, BALE, SSCC));

        assertThat(answer.get("created").toString()).isEqualTo("[\"scUpGood001\"]");
        assertThat(jdbc.queryForObject("""
                SELECT form_data #>> '{main,rows,1,sc_upload_code}' FROM data_submission WHERE uid = 'scUpGood001'""",
            Map.of(), String.class)).isEqualTo(BALE);
        assertThat(jdbc.queryForObject("""
                SELECT form_data #>> '{main,rows,2,sc_upload_code}' FROM data_submission WHERE uid = 'scUpGood001'""",
            Map.of(), String.class)).as("a bale read without its content symbol: no GTIN, so gtins do not judge it")
            .isEqualTo(SSCC);
    }

    @Test
    void aRawScanIsRefusedForItsItemAloneAndNothingOfItIsStored() throws Exception {
        JsonNode answer = upload(VERSIONED, item("scUpRaw0001", SSCC, NET, "]C1" + NET.replaceAll("[()]", "")),
            item("scUpOther01", SSCC, NET));

        assertThat(answer.at("/failed/scUpRaw0001").asText()).isEqualTo("E4130: The code in `sc_upload_code` (row 2 "
            + "of `rows`) is not accepted: it is the code as the camera read it, as app versions before the "
            + "scanned-code release send it: update the app, then scan it again");
        assertThat(answer.get("created").toString()).isEqualTo("[\"scUpOther01\"]");
        assertThat(stored("scUpRaw0001")).isZero();
    }

    @Test
    void eachFieldsSettingsApply() throws Exception {
        JsonNode answer = upload(VERSIONED,
            item("scUpLevel01", NET, NET),
            item("scUpGtin001", SSCC, "(01)06291041500213(21)A1"));

        assertThat(answer.at("/failed/scUpLevel01").asText()).isEqualTo("E4130: The code in `sc_upload_delivery` is "
            + "not accepted: it names a trade item, by its GTIN (01) and serial (21), and this field takes logistic "
            + "units only");
        assertThat(answer.at("/failed/scUpGtin001").asText()).isEqualTo("E4130: The code in `sc_upload_code` (row 1 "
            + "of `rows`) is not accepted: its product, GTIN 06291041500213, is not one this field takes");
        assertThat(stored("scUpLevel01") + stored("scUpGtin001")).isZero();
    }

    @Test
    void theLegacyRouteRefusesThemToo() throws Exception {
        JsonNode answer = upload(LEGACY, item("scUpLegacy1", SSCC, "(01)06973325391877(37)50"),
            item("scUpLegacy2", SSCC, NET));

        assertThat(answer.at("/failed/scUpLegacy1").asText()).isEqualTo("E4130: The code in `sc_upload_code` (row 1 "
            + "of `rows`) is not accepted: (01) and (37) cannot come in one code: scan one label at a time");
        assertThat(answer.get("created").toString()).isEqualTo("[\"scUpLegacy2\"]");
        assertThat(stored("scUpLegacy1")).isZero();
    }

    private static final String VERSIONED = "/api/v1/dataSubmission/bulk?referenceVersion=1";
    private static final String LEGACY = "/api/v1/dataSubmission/bulk";

    private JsonNode upload(String route, String... items) throws Exception {
        MvcResult result = mvc.perform(post(route)
                .header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("[" + String.join(",", items) + "]"))
            .andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    /** An upload item as phones send it, with the delivery's code in the header and one row per row code. */
    private String item(String uid, String delivery, String... rowCodes) throws Exception {
        StringBuilder rows = new StringBuilder();
        for (String code : rowCodes) {
            rows.append(rows.isEmpty() ? "" : ",").append("{\"sc_upload_code\": %s, \"sc_upload_quantity\": 1}"
                .formatted(JSON.writeValueAsString(code)));
        }
        return """
            {"uid": "%s", "form": "%s", "formVersion": "%s", "assignment": "%s", "deleted": false,
             "startEntryTime": "2026-12-28T05:00:00.000Z", "finishedEntryTime": "2026-12-28T05:10:00.000Z",
             "formData": {"main": {"sc_upload_delivery": %s, "rows": [%s]}}}"""
            .formatted(uid, FORM, formVersion, ASSIGNMENT, JSON.writeValueAsString(delivery), rows);
    }

    private int stored(String uid) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM data_submission WHERE uid = :uid",
            Map.of("uid", uid), Integer.class);
        return count == null ? 0 : count;
    }

    private String admin() {
        return "Bearer " + JwtAuthenticationTestUtils.createValidTokenForUser(jwtKey, "admin");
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
