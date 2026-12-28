package org.nmcpye.datarun.web.rest.v1.datasubmission;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.nmcpye.datarun.IntegrationTest;
import org.nmcpye.datarun.config.activation.ActivationSwitches;
import org.nmcpye.datarun.datatemplateelement.scannedcode.ScannedCodeCheckSwitch;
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
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.JSON;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.NET;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.RAW_NET;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.RAW_SSCC;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The scanned-code check switched off, as a deploy leaves it until it is set on ({@link ScannedCodeSeed}'s form):
 * uploads keep scanned values as sent on both routes, the raw codes of apps before the scanned-code release and codes a
 * field's settings would refuse alike, and publishing still checks a field's scan settings, which needs no engine. That
 * nothing loads the engine then is measured in a JVM of its own ({@code NativeLibraryLoadTest}). With the check on:
 * {@link ScannedCodeUploadIT}.
 */
@IntegrationTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ScannedCodeCheckOffIT {

    private static final String VERSIONED = "/api/v1/dataSubmission/bulk?referenceVersion=1";
    private static final String LEGACY = "/api/v1/dataSubmission/bulk";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ActivationSwitches switches;

    @Value("${jhipster.security.authentication.jwt.base64-secret}")
    private String jwtKey;

    private ScannedCodeSeed seed;
    private String formVersion;

    @BeforeAll
    void seed() throws Exception {
        assertThat(switches.isOn(ScannedCodeCheckSwitch.SCANNED_CODE_CHECK)).as("off, as by default").isFalse();
        seed = new ScannedCodeSeed(jdbc, transactionManager);
        formVersion = seed.seed(mvc, jwtKey);
    }

    @Test
    void rawCodesAndCodesTheSettingsWouldRefuseAreKeptAsSentOnBothRoutes() throws Exception {
        JsonNode versioned = upload(VERSIONED, item("scOffRaw001", RAW_SSCC, RAW_NET),
            item("scOffSet001", NET, "(01)06291041500213(21)A1"));
        JsonNode legacy = upload(LEGACY, item("scOffRaw002", RAW_SSCC, RAW_NET));

        assertThat(versioned.get("failed").isEmpty()).as(versioned.toString()).isTrue();
        assertThat(versioned.get("created").toString()).isEqualTo("[\"scOffRaw001\",\"scOffSet001\"]");
        assertThat(legacy.get("created").toString()).as(legacy.toString()).isEqualTo("[\"scOffRaw002\"]");
        assertThat(seed.storedValue("scOffRaw001", "{main,sc_upload_delivery}")).isEqualTo(RAW_SSCC);
        assertThat(seed.storedValue("scOffRaw001", "{main,rows,0,sc_upload_code}")).isEqualTo(RAW_NET);
        assertThat(seed.storedValue("scOffSet001", "{main,sc_upload_delivery}"))
            .as("a trade item in a field for logistic units only").isEqualTo(NET);
        assertThat(seed.storedValue("scOffRaw002", "{main,rows,0,sc_upload_code}")).isEqualTo(RAW_NET);
    }

    @Test
    void publishingStillChecksTheScanSettings() throws Exception {
        MvcResult refused = mvc.perform(post("/api/v1/dataFormTemplates")
                .header("Authorization", ScannedCodeSeed.token(jwtKey, "admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"uid": "scFormOff01", "name": "sc receipt, check off", "deleted": false,
                     "fields": [{"id": "scDeUpHead1", "parent": "main", "type": "ScannedCode",
                                 "scan": {"accepts": [], "gtins": ["06973325391878"]}}],
                     "sections": [{"name": "main"}]}"""))
            .andReturn();

        assertThat(refused.getResponse().getStatus()).isEqualTo(400);
        JsonNode error = JSON.readTree(refused.getResponse().getContentAsString()).get("error");
        assertThat(error.get("error_code").asText()).isEqualTo("E1111");
        assertThat(error.get("message").asText()).contains(
            "accepts is empty: leave it out to accept both levels",
            "gtins holds `06973325391878`, whose check digit is wrong: it should be 7");
    }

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
