package org.nmcpye.datarun.web.rest.v1.datasubmission;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.nmcpye.datarun.IntegrationTest;
import org.nmcpye.datarun.jpa.datasubmission.conflict.ConflictDetection;
import org.nmcpye.datarun.jpa.intake.GoLiveRuleRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.ACTIVITY;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.ASSIGNMENT;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.BALE;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.FIELD_ASSIGNMENT;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.FIELD_USER;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.JSON;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.NET;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.RAW_NET;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.RAW_SSCC;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.SSCC;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Scanned codes through both upload routes ({@link ScannedCodeSeed}'s form), the scanned-code check switched on (off,
 * {@link ScannedCodeCheckOffIT}): a submission whose codes their fields accept is saved; one holding a code its field
 * refuses is answered E4130 for that item alone, naming the field and its row, and nothing of it is stored. Only what
 * is new to the stored submission is checked: its codes, raw ones from apps before the scanned-code release included,
 * never refuse a re-send or an edit of something else. Conflict detection is off, as it is by default, so every
 * re-send reaches the check. A field user's upload is checked as an admin's is, and so is every copy the server keeps
 * apart: a practice upload, one held before its campaign's go-live (a refused one is not held), and a held upload
 * re-sent or released, checked in full, as a new submission is, since a held copy is never compared with. A release
 * that a live upload overtook is superseded, whatever codes its held copy holds.
 */
@IntegrationTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "datarun.activation.scanned-code-check=true")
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

    @Autowired
    private GoLiveRuleRepository goLiveRules;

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
     * versioned route mints new ones): it is saved as before, never refused for the codes the stored record holds.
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

    // ------------------------------------------------------------------ a field user, and the copies kept apart

    @Test
    void aFieldUsersUploadIsCheckedOnBothRoutes() throws Exception {
        JsonNode versioned = uploadAs(FIELD_USER, VERSIONED,
            fieldItem("scUpFld0001", SSCC, NET), fieldItem("scUpFld0002", SSCC, NET, RAW_NET));
        JsonNode legacy = uploadAs(FIELD_USER, LEGACY,
            fieldItem("scUpFld0003", SSCC, NET), fieldItem("scUpFld0004", RAW_SSCC, NET));

        assertThat(versioned.get("created").toString()).isEqualTo("[\"scUpFld0001\"]");
        assertThat(versioned.at("/failed/scUpFld0002").asText()).startsWith("E4130: The code in `sc_upload_code` (row 2 "
            + "of `rows`) is not accepted: it is the code as the camera read it");
        assertThat(legacy.get("created").toString()).isEqualTo("[\"scUpFld0003\"]");
        assertThat(legacy.at("/failed/scUpFld0004").asText()).startsWith("E4130: The code in `sc_upload_delivery` is "
            + "not accepted: it is the code as the camera read it");
        assertThat(seed.stored("scUpFld0002") + seed.stored("scUpFld0004")).isZero();
    }

    /** A practice upload is checked as a live one: a refused one is answered E4130 and kept nowhere. */
    @Test
    void aPracticeUploadIsCheckedAndARefusedOneIsKeptNowhere() throws Exception {
        JsonNode answer = uploadAs(FIELD_USER, PRACTICE,
            fieldItem("scUpPrac001", SSCC, NET), fieldItem("scUpPrac002", SSCC, RAW_NET));

        assertThat(answer.get("created").toString()).isEqualTo("[\"scUpPrac001\"]");
        assertThat(seed.held("scUpPrac001")).singleElement()
            .satisfies(held -> assertThat(held).containsEntry("reason", "PRACTICE").containsEntry("state", "HELD"));
        assertThat(seed.stored("scUpPrac001")).as("practice stays out of the real data").isZero();
        assertThat(answer.at("/failed/scUpPrac002").asText()).startsWith("E4130: The code in `sc_upload_code` (row 1 "
            + "of `rows`) is not accepted: it is the code as the camera read it");
        assertThat(seed.held("scUpPrac002")).isEmpty();
        assertThat(seed.stored("scUpPrac002")).isZero();
    }

    /** Before the campaign's go-live, an upload is held only once its codes pass: a refused one is not held. */
    @Test
    void beforeGoLiveARefusedCodeIsNotHeld() throws Exception {
        try {
            goLiveRules.put(ACTIVITY, null, null, FAR_FUTURE, null, "sc-test");

            JsonNode answer = uploadAs(FIELD_USER, VERSIONED,
                fieldItem("scUpHeld001", SSCC, NET), fieldItem("scUpHeld002", NET, NET));

            assertThat(answer.get("created").toString()).isEqualTo("[\"scUpHeld001\"]");
            assertThat(seed.held("scUpHeld001")).singleElement().satisfies(held -> assertThat(held)
                .containsEntry("reason", "BEFORE_GO_LIVE").containsEntry("state", "HELD"));
            assertThat(seed.stored("scUpHeld001")).isZero();
            assertThat(answer.at("/failed/scUpHeld002").asText()).isEqualTo("E4130: The code in "
                + "`sc_upload_delivery` is not accepted: it names a trade item, by its GTIN (01) and serial (21), and "
                + "this field takes logistic units only");
            assertThat(seed.held("scUpHeld002")).isEmpty();
        } finally {
            noGoLive();
        }
    }

    /**
     * A released copy is checked in full, as a new submission is: one held with a code its field refuses (as a server
     * before the scanned-code release kept one) fails with E4130 and stays held; one whose codes pass is saved.
     */
    @Test
    void aReleasedCopyIsCheckedInFull() throws Exception {
        try {
            goLiveRules.put(ACTIVITY, null, null, FAR_FUTURE, null, "sc-test");
            JsonNode held = uploadAs(FIELD_USER, VERSIONED,
                fieldItem("scUpRel0001", SSCC, NET), fieldItem("scUpRel0002", SSCC, NET));
            assertThat(held.get("created").toString()).isEqualTo("[\"scUpRel0001\",\"scUpRel0002\"]");
            seed.heldValueReplaced("scUpRel0001", "{formData,main,rows,0,sc_upload_code}", NET, RAW_NET);

            JsonNode released = release("scUpRel0001", "scUpRel0002");

            assertThat(released.at("/failed/scUpRel0001").asText()).as(released.toString())
                .isEqualTo("E4130 (uploader sc-user-field)");
            assertThat(released.get("released").toString()).isEqualTo("[\"scUpRel0002\"]");
            assertThat(seed.stored("scUpRel0001")).isZero();
            assertThat(seed.held("scUpRel0001")).singleElement().satisfies(row -> {
                assertThat(row).containsEntry("state", "HELD");
                assertThat((String) row.get("last_release_error")).startsWith("E4130");
            });
            assertThat(seed.stored("scUpRel0002")).isOne();
        } finally {
            noGoLive();
        }
    }

    /**
     * A held upload re-sent is checked in full, as a new submission is: the held copy is never compared with, so a code
     * its field refuses that the held copy holds (as a server before the scanned-code release kept one) is refused,
     * and the held copy stays as it was.
     */
    @Test
    void aHeldUploadReSentIsCheckedInFull() throws Exception {
        try {
            goLiveRules.put(ACTIVITY, null, null, FAR_FUTURE, null, "sc-test");
            JsonNode held = uploadAs(FIELD_USER, VERSIONED, fieldItem("scUpReHld01", SSCC, NET));
            assertThat(held.get("created").toString()).isEqualTo("[\"scUpReHld01\"]");
            seed.heldValueReplaced("scUpReHld01", "{formData,main,rows,0,sc_upload_code}", NET, RAW_NET);

            JsonNode again = uploadAs(FIELD_USER, VERSIONED, fieldItem("scUpReHld01", SSCC, RAW_NET));

            assertThat(again.at("/failed/scUpReHld01").asText()).as(again.toString()).startsWith("E4130: The code in "
                + "`sc_upload_code` (row 1 of `rows`) is not accepted: it is the code as the camera read it");
            assertThat(seed.held("scUpReHld01")).singleElement().satisfies(row -> assertThat(row)
                .containsEntry("reason", "BEFORE_GO_LIVE").containsEntry("state", "HELD"));
            assertThat(seed.heldValue("scUpReHld01", "{formData,main,rows,0,sc_upload_code}")).isEqualTo(RAW_NET);
            assertThat(seed.stored("scUpReHld01")).isZero();
        } finally {
            noGoLive();
        }
    }

    /**
     * A release that a live upload of the same submission overtook is superseded, never failed for its held copy's
     * codes: the held copy, holding a code its field refuses, is set aside, and the real data stays as the live upload
     * saved it.
     */
    @Test
    void aReleaseALiveUploadOvertookIsSupersededWhateverItsCodes() throws Exception {
        try {
            goLiveRules.put(ACTIVITY, null, null, FAR_FUTURE, null, "sc-test");
            JsonNode held = uploadAs(FIELD_USER, VERSIONED, fieldItem("scUpSuper01", SSCC, NET));
            assertThat(held.get("created").toString()).isEqualTo("[\"scUpSuper01\"]");
            seed.heldValueReplaced("scUpSuper01", "{formData,main,rows,0,sc_upload_code}", NET, RAW_NET);
            noGoLive();
            JsonNode live = uploadAs(FIELD_USER, VERSIONED, fieldItem("scUpSuper01", SSCC, NET, BALE));
            assertThat(live.get("created").toString()).as(live.toString()).isEqualTo("[\"scUpSuper01\"]");

            JsonNode released = release("scUpSuper01");

            assertThat(released.get("superseded").toString()).as(released.toString()).isEqualTo("[\"scUpSuper01\"]");
            assertThat(released.get("failed").isEmpty()).isTrue();
            assertThat(seed.held("scUpSuper01")).singleElement().satisfies(row -> {
                assertThat(row).containsEntry("state", "SUPERSEDED");
                assertThat(row.get("last_release_error")).isNull();
            });
            assertThat(seed.storedValue("scUpSuper01", "{main,rows,1,sc_upload_code}")).isEqualTo(BALE);
            assertThat(seed.storedValue("scUpSuper01", "{main,rows,0,sc_upload_code}")).isEqualTo(NET);
        } finally {
            noGoLive();
        }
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
    private static final String PRACTICE = "/api/v1/dataSubmission/bulk/practice?referenceVersion=1";
    private static final Instant FAR_FUTURE = Instant.parse("2099-01-01T00:00:00Z");

    private void noGoLive() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> jdbc.update(
            "DELETE FROM go_live_rule WHERE activity_uid = :activity", Map.of("activity", ACTIVITY)));
    }

    private JsonNode release(String... uids) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/admin/heldSubmissions/release")
                .header("Authorization", ScannedCodeSeed.token(jwtKey, "admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("uids", uids))))
            .andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode upload(String route, String... items) throws Exception {
        return uploadAs("admin", route, items);
    }

    private JsonNode uploadAs(String login, String route, String... items) throws Exception {
        MvcResult result = mvc.perform(post(route)
                .header("Authorization", ScannedCodeSeed.token(jwtKey, login))
                .contentType(MediaType.APPLICATION_JSON)
                .content("[" + String.join(",", items) + "]"))
            .andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private String item(String uid, String delivery, String... rowCodes) {
        return ScannedCodeSeed.item(uid, formVersion, ASSIGNMENT, delivery, rowCodes);
    }

    private String fieldItem(String uid, String delivery, String... rowCodes) {
        return ScannedCodeSeed.item(uid, formVersion, FIELD_ASSIGNMENT, delivery, rowCodes);
    }
}
