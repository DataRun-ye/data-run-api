package org.nmcpye.datarun.web.rest.v1.datasubmission;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.nmcpye.datarun.IntegrationTest;
import org.nmcpye.datarun.jpa.datasubmission.conflict.ConflictDetection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.BALE;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.FIELD_ASSIGNMENT;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.FIELD_USER;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.JSON;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.NET;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.OTHER_ASSIGNMENT;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.RAW_NET;
import static org.nmcpye.datarun.web.rest.v1.datasubmission.ScannedCodeSeed.SSCC;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Scanned codes with conflict detection and the scanned-code check switched on ({@link ScannedCodeSeed}'s form, its
 * field user's records): a copy that would be kept aside is checked first, on both routes, so a conflict never keeps a
 * code its field refuses. After a server-side edit, a copy holding a new refused code is answered E4130 and nothing is
 * kept aside; one whose codes pass is kept aside. After a move out of the uploader's reach, a copy holding a new
 * refused code keeps the access refusal it has without detection, and nothing is kept aside. While a conflict is open,
 * another copy holding a new refused code is answered E4130 and the kept copy stays; one whose codes pass replaces it.
 */
@IntegrationTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {"datarun.activation.conflict-detection=true",
    "datarun.activation.scanned-code-check=true"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ScannedCodeConflictIT {

    private static final String VERSIONED = "/api/v1/dataSubmission/bulk?referenceVersion=1";
    private static final String LEGACY = "/api/v1/dataSubmission/bulk";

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
        assertThat(conflictDetection.isOn()).as("detection on").isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {VERSIONED, LEGACY})
    void afterAServerSideEditACopyWithANewRefusedCodeIsRefusedAndNothingIsKeptAside(String route) throws Exception {
        String uid = uid("scCfBad", route);
        storedByTheFieldUser(uid);
        seed.edit(uid, "admin", 5);

        JsonNode answer = upload(route, item(uid, SSCC, NET, RAW_NET));

        assertThat(answer.at("/failed/" + uid).asText()).startsWith("E4130: The code in `sc_upload_code` (row 2 of "
            + "`rows`) is not accepted: it is the code as the camera read it");
        assertThat(seed.conflicts(uid)).isEmpty();
        assertThat(seed.storedValue(uid, "{main,rows,0,sc_upload_quantity}")).isEqualTo("5");
        assertThat(seed.storedValue(uid, "{main,rows,1}")).isNull();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {VERSIONED, LEGACY})
    void afterAServerSideEditACopyWhoseCodesPassIsKeptAside(String route) throws Exception {
        String uid = uid("scCfKep", route);
        storedByTheFieldUser(uid);
        seed.edit(uid, "admin", 5);

        JsonNode answer = upload(route, item(uid, SSCC, NET, BALE));

        assertThat(answer.get("updated").toString()).as(answer.toString()).isEqualTo("[\"" + uid + "\"]");
        assertThat(seed.conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("state", "OPEN").containsEntry("cause", "SERVER_SIDE_CHANGE"));
        assertThat(seed.storedValue(uid, "{main,rows,1}")).as("the submission stays as the server has it").isNull();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {VERSIONED, LEGACY})
    void afterAMoveOutOfReachACopyWithANewRefusedCodeKeepsItsAccessRefusal(String route) throws Exception {
        String uid = uid("scCfMov", route);
        storedByTheFieldUser(uid);
        seed.move(uid, "admin", OTHER_ASSIGNMENT);

        JsonNode refused = upload(route, item(uid, SSCC, NET, RAW_NET));

        assertThat(refused.at("/failed/" + uid).asText()).as(refused.toString()).startsWith("E4124");
        assertThat(seed.conflicts(uid)).isEmpty();

        JsonNode keptAside = upload(route, item(uid, SSCC, NET, BALE));

        assertThat(keptAside.get("updated").toString()).as(keptAside.toString()).isEqualTo("[\"" + uid + "\"]");
        assertThat(seed.conflicts(uid)).singleElement().satisfies(conflict -> assertThat(conflict)
            .containsEntry("state", "OPEN").containsEntry("cause", "SERVER_SIDE_CHANGE"));
    }

    /**
     * While the uploader's conflict is open, another copy replaces the kept one only once its codes pass: one holding a
     * new refused code is answered E4130 and the kept copy stays as it was; one whose codes pass replaces it.
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {VERSIONED, LEGACY})
    void whileAConflictIsOpenAnotherCopyReplacesTheKeptOneOnlyOnceItsCodesPass(String route) throws Exception {
        String uid = uid("scCfOpn", route);
        storedByTheFieldUser(uid);
        seed.edit(uid, "admin", 5);
        JsonNode first = upload(route, item(uid, SSCC, NET, BALE));
        assertThat(first.get("updated").toString()).as(first.toString()).isEqualTo("[\"" + uid + "\"]");
        Map<String, Object> kept = seed.conflicts(uid).get(0);

        JsonNode refused = upload(route, item(uid, SSCC, NET, BALE, RAW_NET));

        assertThat(refused.at("/failed/" + uid).asText()).as(refused.toString()).startsWith("E4130: The code in "
            + "`sc_upload_code` (row 3 of `rows`) is not accepted: it is the code as the camera read it");
        assertThat(seed.conflicts(uid)).singleElement().satisfies(conflict -> {
            assertThat(conflict).containsEntry("state", "OPEN").containsEntry("version", kept.get("version"))
                .containsEntry("resend_count", kept.get("resend_count"));
            assertThat(String.valueOf(conflict.get("phone_copy"))).isEqualTo(String.valueOf(kept.get("phone_copy")));
        });

        JsonNode replaced = upload(route, item(uid, SSCC, NET, BALE, SSCC));

        assertThat(replaced.get("updated").toString()).as(replaced.toString()).isEqualTo("[\"" + uid + "\"]");
        assertThat(seed.conflicts(uid)).singleElement().satisfies(conflict -> {
            assertThat(conflict).containsEntry("state", "OPEN")
                .containsEntry("version", (Long) kept.get("version") + 1);
            assertThat(String.valueOf(conflict.get("phone_copy"))).isNotEqualTo(String.valueOf(kept.get("phone_copy")));
        });
        assertThat(seed.storedValue(uid, "{main,rows,1}")).as("the submission stays as the server has it").isNull();
    }

    /** The field user's record, stored before this release: a bale's SSCC in the header and one net in its rows. */
    private void storedByTheFieldUser(String uid) throws Exception {
        String document = """
            {"main": {"sc_upload_delivery": %s, "rows": [
              {"_id": "%sr1", "sc_upload_code": %s, "sc_upload_quantity": 1}]}}"""
            .formatted(JSON.writeValueAsString(SSCC), uid, JSON.writeValueAsString(NET));
        seed.storedBefore(uid, FIELD_USER, FIELD_ASSIGNMENT, formVersion, document);
    }

    private static String uid(String prefix, String route) {
        return prefix + (route.equals(VERSIONED) ? "V001" : "L001");
    }

    private String item(String uid, String delivery, String... rowCodes) {
        return ScannedCodeSeed.item(uid, formVersion, FIELD_ASSIGNMENT, delivery, rowCodes);
    }

    private JsonNode upload(String route, String... items) throws Exception {
        MvcResult result = mvc.perform(post(route)
                .header("Authorization", ScannedCodeSeed.token(jwtKey, FIELD_USER))
                .contentType(MediaType.APPLICATION_JSON)
                .content("[" + String.join(",", items) + "]"))
            .andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return JSON.readTree(result.getResponse().getContentAsString());
    }
}
