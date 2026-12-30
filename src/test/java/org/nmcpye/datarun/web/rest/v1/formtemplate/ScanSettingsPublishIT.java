package org.nmcpye.datarun.web.rest.v1.formtemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * A scanned-code field's {@code scan} settings through the real routes: the authoring route stores good settings and
 * refuses bad ones with E1111, naming each problem; the phones' route serves the settings with the field. Ids and
 * names are invented.
 */
@IntegrationTest
@AutoConfigureMockMvc
class ScanSettingsPublishIT {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Value("${jhipster.security.authentication.jwt.base64-secret}")
    private String jwtKey;

    @BeforeEach
    void dataElements() {
        dataElement("scDeCode001", "sc_publish_code", "ScannedCode");
        dataElement("scDeQty0001", "sc_publish_quantity", "IntegerZeroOrPositive");
        dataElement("scDeEntry01", "sc_publish_entry", "Text");
        dataElement("scDeDay0001", "sc_publish_day", "Date");
        dataElement("scDeEntSel1", "sc_publish_entry_choice", "SelectOne");
        dataElement("scDeExpect1", "sc_publish_expected", "IntegerZeroOrPositive");
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.update("""
                INSERT INTO option_set (id, uid, code, name, created_by)
                VALUES ('sc-os-entry', 'scOsEntry01', 'scOsEntry01', 'sc entry methods', 'sc-test'),
                       ('sc-os-half', 'scOsHalf001', 'scOsHalf001', 'sc scanned only', 'sc-test')
                ON CONFLICT DO NOTHING""", Map.of());
            jdbc.update("""
                INSERT INTO option_value (id, uid, code, name, option_set_id, sort_order, deleted_at, created_by)
                VALUES ('sc-ov-scanned', 'scOvScan001', 'SCANNED', 'Scanned', 'sc-os-entry', 1, NULL, 'sc-test'),
                       ('sc-ov-typed', 'scOvType001', 'TYPED', 'Typed', 'sc-os-entry', 2, NULL, 'sc-test'),
                       ('sc-ov-h-scanned', 'scOvScan002', 'SCANNED', 'Scanned', 'sc-os-half', 1, NULL, 'sc-test'),
                       ('sc-ov-h-typed', 'scOvType002', 'TYPED', 'Typed', 'sc-os-half', 2, now(), 'sc-test')
                ON CONFLICT DO NOTHING""", Map.of());
        });
    }

    @Test
    void goodSettingsAreStoredAndServedToPhonesWithTheField() throws Exception {
        String scan = """
            {"accepts": ["LOGISTIC_UNIT", "TRADE_ITEM"],
             "levelLabels": {"LOGISTIC_UNIT": {"ar": "بندل", "en": "Bale"}, "TRADE_ITEM": {"ar": "ناموسية"}},
             "gtins": ["06973325391877"],
             "fills": {"count": "sc_publish_quantity", "entryMethod": "sc_publish_entry"},
             "expectedCount": "sc_publish_expected"}""";

        MvcResult published = publish("scFormGood1", scan, "rows", true);

        assertThat(published.getResponse().getStatus()).as(published.getResponse().getContentAsString())
            .isEqualTo(200);
        JsonNode stored = JSON.readTree(jdbc.queryForObject("""
                SELECT f::text FROM data_template_version v, jsonb_array_elements(v.fields) f
                WHERE v.template_uid = 'scFormGood1' AND f ->> 'id' = 'scDeCode001'""", Map.of(), String.class));
        assertThat(stored.get("scan")).isEqualTo(JSON.readTree(scan));
        assertThat(stored.get("valueTypeRendering").asText()).as("no rendering of its own").isEqualTo("DEFAULT");

        JsonNode served = servedField("scFormGood1", "scDeCode001");
        assertThat(served.get("scan")).isEqualTo(JSON.readTree(scan));
        assertThat(served.has("gs1Enabled")).isFalse();
    }

    @Test
    void aScannedFieldOutsideAnyRepeatTakesSettingsThatFillItsSection() throws Exception {
        String scan = """
            {"accepts": ["LOGISTIC_UNIT"], "fills": {"count": "sc_publish_quantity"}}""";

        MvcResult published = publish("scFormGood2", scan, "receipt", false);

        assertThat(published.getResponse().getStatus()).as(published.getResponse().getContentAsString())
            .isEqualTo(200);
        assertThat(servedField("scFormGood2", "scDeCode001").get("scan")).isEqualTo(JSON.readTree(scan));
    }

    @Test
    void badSettingsAreRefusedWithEachProblemAndNothingIsStored() throws Exception {
        MvcResult refused = publish("scFormBad01", """
            {"accepts": ["BALE"], "levelLabels": {"TRADE_ITEM": {"ar": ""}}, "gtins": ["06973325391878"],
             "fills": {"count": "sc_publish_entry", "entryMethod": "sc_publish_day"},
             "expectedCount": "sc_publish_quantity"}""", "rows", true);

        assertThat(refused.getResponse().getStatus()).isEqualTo(400);
        JsonNode error = JSON.readTree(refused.getResponse().getContentAsString()).get("error");
        assertThat(error.get("error_code").asText()).isEqualTo("E1111");
        assertThat(error.get("message").asText()).contains(
            "Element: sc_publish_code",
            "accepts holds `BALE`, which is no level: the levels are LOGISTIC_UNIT and TRADE_ITEM",
            "levelLabels names TRADE_ITEM, which accepts leaves out: label only the levels the field accepts",
            "levelLabels.TRADE_ITEM has an empty text for `ar`: give the word, or leave the locale out",
            "gtins holds `06973325391878`, whose check digit is wrong: it should be 7",
            "fills.count names `sc_publish_entry`, whose type is Text: count needs a number field",
            "fills.entryMethod names `sc_publish_day`, which is outside any repeated section: a fill writes beside "
                + "the scanned field, in the rows of `rows`",
            "expectedCount names `sc_publish_quantity`, which is in the rows of `rows`: the expected count is the "
                + "record's");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM data_template_version WHERE template_uid = 'scFormBad01'",
            Map.of(), Integer.class)).isZero();
    }

    /**
     * An entry method may go to a SelectOne whose option set holds options coded SCANNED and TYPED, as the field names
     * it; a deleted option counts for none.
     */
    @Test
    void anEntryMethodSelectOneNeedsAnOptionInUseForEachEntryMethod() throws Exception {
        MvcResult published = publishWithEntryChoice("scFormGood3", "scOsEntry01");
        MvcResult refused = publishWithEntryChoice("scFormBad03", "scOsHalf001");

        assertThat(published.getResponse().getStatus()).as(published.getResponse().getContentAsString())
            .isEqualTo(200);
        assertThat(refused.getResponse().getStatus()).isEqualTo(400);
        assertThat(JSON.readTree(refused.getResponse().getContentAsString()).at("/error/message").asText())
            .contains("fills.entryMethod names `sc_publish_entry_choice`, whose option set `scOsHalf001` has no option "
                + "coded TYPED: entryMethod writes SCANNED or TYPED, so its options need those codes");
    }

    /**
     * The entry method's option set is read whatever positions its rows hold: written outside the API, a row can hold
     * 0 or none. The set goes afterwards, so that no other test reads its rows.
     */
    @Test
    void anEntryMethodSetIsCheckedWhateverPositionsItsRowsHold() throws Exception {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.update("""
                INSERT INTO option_set (id, uid, code, name, created_by)
                VALUES ('sc-os-odd', 'scOsOdd0001', 'scOsOdd0001', 'sc entry methods odd positions', 'sc-test')
                ON CONFLICT DO NOTHING""", Map.of());
            jdbc.update("""
                INSERT INTO option_value (id, uid, code, name, option_set_id, sort_order, deleted_at, created_by)
                VALUES ('sc-ov-o-scanned', 'scOvScan003', 'SCANNED', 'Scanned', 'sc-os-odd', 0, NULL, 'sc-test'),
                       ('sc-ov-o-typed', 'scOvType003', 'TYPED', 'Typed', 'sc-os-odd', NULL, NULL, 'sc-test')
                ON CONFLICT DO NOTHING""", Map.of());
        });

        try {
            MvcResult published = publishWithEntryChoice("scFormGood4", "scOsOdd0001");

            assertThat(published.getResponse().getStatus()).as(published.getResponse().getContentAsString())
                .isEqualTo(200);
        } finally {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                jdbc.update("DELETE FROM option_value WHERE option_set_id = 'sc-os-odd'", Map.of());
                jdbc.update("DELETE FROM option_set WHERE id = 'sc-os-odd'", Map.of());
            });
        }
    }

    @Test
    void settingsOnAFieldThatIsNotScannedAreRefused() throws Exception {
        MvcResult refused = mvc.perform(post("/api/v1/dataFormTemplates")
                .header("Authorization", "Bearer " + JwtAuthenticationTestUtils.createValidTokenForUser(jwtKey, "admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"uid": "scFormBad02", "name": "sc not scanned",
                     "fields": [{"id": "scDeQty0001", "parent": "main", "type": "IntegerZeroOrPositive", "scan": {}}],
                     "sections": [{"name": "main"}]}"""))
            .andReturn();

        assertThat(refused.getResponse().getStatus()).isEqualTo(400);
        assertThat(JSON.readTree(refused.getResponse().getContentAsString()).at("/error/message").asText())
            .contains("scan settings are for a ScannedCode field; this field is IntegerZeroOrPositive");
    }

    /**
     * Publishes a form whose section {@code main} holds a date and an expected count, and whose section
     * {@code section}, inside it, holds the scanned field, a quantity and an entry method.
     */
    private MvcResult publish(String formUid, String scan, String section, boolean repeatable) throws Exception {
        return mvc.perform(post("/api/v1/dataFormTemplates")
                .header("Authorization", "Bearer " + JwtAuthenticationTestUtils.createValidTokenForUser(jwtKey, "admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"uid": "%s", "name": "sc receipt %s", "deleted": false,
                     "fields": [
                       {"id": "scDeDay0001", "parent": "main", "type": "Date"},
                       {"id": "scDeExpect1", "parent": "main", "type": "IntegerZeroOrPositive"},
                       {"id": "scDeCode001", "parent": "%s", "type": "ScannedCode", "scan": %s},
                       {"id": "scDeQty0001", "parent": "%s", "type": "IntegerZeroOrPositive"},
                       {"id": "scDeEntry01", "parent": "%s", "type": "Text"}],
                     "sections": [{"name": "main"},
                                  {"name": "%s", "parent": "main", "repeatable": %s}]}"""
                    .formatted(formUid, formUid, section, scan, section, section, section, repeatable)))
            .andReturn();
    }

    /** Publishes a form whose rows hold the scanned field and an entry method chosen from {@code optionSet}. */
    private MvcResult publishWithEntryChoice(String formUid, String optionSet) throws Exception {
        return mvc.perform(post("/api/v1/dataFormTemplates")
                .header("Authorization", "Bearer " + JwtAuthenticationTestUtils.createValidTokenForUser(jwtKey, "admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"uid": "%s", "name": "sc receipt %s", "deleted": false,
                     "fields": [
                       {"id": "scDeCode001", "parent": "rows", "type": "ScannedCode",
                        "scan": {"fills": {"entryMethod": "sc_publish_entry_choice"}}},
                       {"id": "scDeEntSel1", "parent": "rows", "type": "SelectOne", "optionSet": "%s"}],
                     "sections": [{"name": "main"}, {"name": "rows", "parent": "main", "repeatable": true}]}"""
                    .formatted(formUid, formUid, optionSet)))
            .andReturn();
    }

    /** The field as phones read it: the list of versions, {@code GET formTemplateVersions?paged=false}. */
    private JsonNode servedField(String formUid, String fieldId) throws Exception {
        MvcResult read = mvc.perform(get("/api/v1/formTemplateVersions?paged=false")
                .header("Authorization", "Bearer " + JwtAuthenticationTestUtils.createValidTokenForUser(jwtKey, "admin")))
            .andReturn();
        assertThat(read.getResponse().getStatus()).isEqualTo(200);
        for (JsonNode version : JSON.readTree(read.getResponse().getContentAsString()).get("formTemplateVersions")) {
            if (formUid.equals(version.path("templateUid").asText())) {
                for (JsonNode field : version.get("fields")) {
                    if (fieldId.equals(field.path("id").asText())) {
                        return field;
                    }
                }
            }
        }
        throw new AssertionError("No served field " + fieldId + " in form " + formUid);
    }

    private void dataElement(String uid, String name, String type) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> jdbc.update("""
                INSERT INTO data_element (id, uid, code, name, type, created_by)
                VALUES (:id, :uid, :uid, :name, :type, 'sc-test')
                ON CONFLICT DO NOTHING""",
            Map.of("id", "sc-de-" + uid, "uid", uid, "name", name, "type", type)));
    }
}
