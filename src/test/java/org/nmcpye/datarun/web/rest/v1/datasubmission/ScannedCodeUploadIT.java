package org.nmcpye.datarun.web.rest.v1.datasubmission;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.nmcpye.datarun.IntegrationTest;
import org.nmcpye.datarun.jpa.datasubmission.conflict.ConflictDetection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.ASSIGNMENT;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.BALE;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.JSON;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.NET;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.RAW_NET;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.RAW_SSCC;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.SSCC;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Scanned codes through both upload routes ({@link ScannedCodeSeed}'s form): a submission whose codes their fields
 * accept is saved; one holding a code its field refuses is answered E4130 for that item alone, naming the field and its
 * row, and nothing of it is stored. Only what is new is checked: a stored submission's codes, raw ones from apps before
 * the scanned-code release included, never refuse a re-send or an edit of something else. Conflict detection is off,
 * as it is by default, so every re-send reaches the check.
 */
@IntegrationTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ScannedCodeUploadIT {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ConflictDetection conflictDetection;

    @Value("${jhipster.security.authentication.jwt.base64-secret}")
    private String jwtKey;

    private ScannedCodeSeed seed;
    private String formVersion;

    @BeforeAll
    void seed() throws Exception {
        seed = new ScannedCodeSeed(jdbc, transactionManager);
        formVersion = seed.seed(mvc, jwtKey);
    }

    @Test
    void codesTheirFieldsAcceptAreSavedAsSent() throws Exception {
        JsonNode answer = upload(VERSIONED, item("scUpGood001", SSCC, NET, BALE, SSCC));

        assertThat(answer.get("created").toString()).isEqualTo("[\"scUpGood001\"]");
        assertThat(seed.storedValue("scUpGood001", "{main,rows,1,sc_upload_code}")).isEqualTo(BALE);
        assertThat(seed.storedValue("scUpGood001", "{main,rows,2,sc_upload_code}"))
            .as("a bale read without its content symbol: no GTIN, so gtins do not judge it").isEqualTo(SSCC);
    }

    @Test
    void aRawScanIsRefusedForItsItemAloneAndNothingOfItIsStored() throws Exception {
        JsonNode answer = upload(VERSIONED, item("scUpRaw0001", SSCC, NET, "]C1" + NET.replaceAll("[()]", "")),
            item("scUpOther01", SSCC, NET));

        assertThat(answer.at("/failed/scUpRaw0001").asText()).isEqualTo("E4130: The code in `sc_upload_code` (row 2 "
            + "of `rows`) is not accepted: it is the code as the camera read it, as app versions before the "
            + "scanned-code release send it: update the app, then scan it again");
        assertThat(answer.get("created").toString()).isEqualTo("[\"scUpOther01\"]");
        assertThat(seed.stored("scUpRaw0001")).isZero();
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
        assertThat(seed.stored("scUpLevel01") + seed.stored("scUpGtin001")).isZero();
    }

    @Test
    void theLegacyRouteRefusesThemToo() throws Exception {
        JsonNode answer = upload(LEGACY, item("scUpLegacy1", SSCC, "(01)06973325391877(37)50"),
            item("scUpLegacy2", SSCC, NET));

        assertThat(answer.at("/failed/scUpLegacy1").asText()).isEqualTo("E4130: The code in `sc_upload_code` (row 1 "
            + "of `rows`) is not accepted: (01) and (37) cannot come in one code: scan one label at a time");
        assertThat(answer.get("created").toString()).isEqualTo("[\"scUpLegacy2\"]");
        assertThat(seed.stored("scUpLegacy1")).isZero();
    }

    // ------------------------------------------------------------------ only what is new

    /**
     * A record stored with raw codes, re-sent unchanged on either route, with detection off and without row ids (so the
     * versioned route mints new ones): it is saved as before, never refused for the codes the server already holds.
     */
    @Test
    void aStoredRecordReSentUnchangedIsNotRefusedForTheCodesItHolds() throws Exception {
        assertThat(conflictDetection.isOn()).as("detection off, as by default").isFalse();
        storedWithRawCodes("scUpKeep001");
        storedWithRawCodes("scUpKeep002");

        JsonNode versioned = upload(VERSIONED, item("scUpKeep001", RAW_SSCC, RAW_NET, NET));
        JsonNode legacy = upload(LEGACY, item("scUpKeep002", RAW_SSCC, RAW_NET, NET));

        assertThat(versioned.get("failed").isEmpty()).as(versioned.toString()).isTrue();
        assertThat(versioned.get("updated").toString()).isEqualTo("[\"scUpKeep001\"]");
        assertThat(legacy.get("failed").isEmpty()).as(legacy.toString()).isTrue();
        assertThat(legacy.get("updated").toString()).isEqualTo("[\"scUpKeep002\"]");
    }

    /** An edit of something else in a record that holds raw codes is saved, and the codes stay as they were. */
    @Test
    void anEditOfSomethingElseInARecordHoldingRawCodesIsSaved() throws Exception {
        storedWithRawCodes("scUpEdit001");
        String edited = item("scUpEdit001", RAW_SSCC, NET, RAW_NET).replace("\"sc_upload_quantity\": 1}]",
            "\"sc_upload_quantity\": 46}]");

        JsonNode answer = upload(VERSIONED, edited);

        assertThat(answer.get("updated").toString()).as(answer.toString()).isEqualTo("[\"scUpEdit001\"]");
        assertThat(seed.storedValue("scUpEdit001", "{main,rows,1,sc_upload_quantity}")).isEqualTo("46");
        assertThat(seed.storedValue("scUpEdit001", "{main,rows,1,sc_upload_code}")).isEqualTo(RAW_NET);
        assertThat(seed.storedValue("scUpEdit001", "{main,sc_upload_delivery}")).isEqualTo(RAW_SSCC);
    }

    /** A raw code added to a stored record is new, so it is checked and refused; the record stays as stored. */
    @Test
    void aRawCodeAddedToAStoredRecordIsRefused() throws Exception {
        storedWithRawCodes("scUpAdd0001");

        JsonNode answer = upload(VERSIONED, item("scUpAdd0001", RAW_SSCC, RAW_NET, NET, "]C1" + "00069733253918768281"));

        assertThat(answer.at("/failed/scUpAdd0001").asText()).startsWith("E4130: The code in `sc_upload_code` (row 3 "
            + "of `rows`) is not accepted: it is the code as the camera read it");
        assertThat(seed.storedValue("scUpAdd0001", "{main,rows}")).doesNotContain("68281");
    }

    /** A stored record holding a raw code in its header and its first row, and a valid net in its second. */
    private void storedWithRawCodes(String uid) throws Exception {
        String document = """
            {"main": {"sc_upload_delivery": %s, "rows": [
              {"_id": "%sr1", "sc_upload_code": %s, "sc_upload_quantity": 1},
              {"_id": "%sr2", "sc_upload_code": %s, "sc_upload_quantity": 1}]}}"""
            .formatted(JSON.writeValueAsString(RAW_SSCC), uid, JSON.writeValueAsString(RAW_NET), uid,
                JSON.writeValueAsString(NET));
        seed.storedBefore(uid, "admin", ASSIGNMENT, formVersion, document);
    }

    private static final String VERSIONED = "/api/v1/dataSubmission/bulk?referenceVersion=1";
    private static final String LEGACY = "/api/v1/dataSubmission/bulk";

    private JsonNode upload(String route, String... items) throws Exception {
        MvcResult result = mvc.perform(post(route)
                .header("Authorization", ScannedCodeSeed.token(jwtKey, "admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("[" + String.join(",", items) + "]"))
            .andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private String item(String uid, String delivery, String... rowCodes) {
        return ScannedCodeSeed.item(uid, formVersion, ASSIGNMENT, delivery, rowCodes);
    }
}
