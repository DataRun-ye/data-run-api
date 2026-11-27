package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G3;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.item;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.ordinary;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.uid;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ACTIVITY;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ADMIN;
import static org.nmcpye.datarun.characterization.a2.A2Seed.EDITOR;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FORM_A;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_THREE;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_TWO;
import static org.nmcpye.datarun.characterization.a2.A2Seed.VILLAGE_2;
import static org.nmcpye.datarun.characterization.a2.A2Seed.VILLAGE_3;
import static org.nmcpye.datarun.characterization.a2.A2Seed.VILLAGE_5;
import static org.nmcpye.datarun.characterization.a2.A2Seed.version;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * An assignment with any submission, live or deleted, or any upload held for it that can still be released, keeps its
 * team, org unit and activity (E1124), on every admin route that saves an assignment: {@code PUT /{uid}},
 * {@code POST}, {@code POST /bulk} and {@code POST /return}, under {@code /api/v1} and {@code /api/custom}. Its forms,
 * name, day and soft delete still change; an assignment without submissions, or with practice uploads only, may still
 * change its team. Two assignments of team two are made for each test and removed after it.
 * Not a golden: it reads the database directly.
 */
class UsedAssignmentScopeIT extends A2GoldenSupport {

    private static final String USED = "a2AsgUsed01";
    private static final String FREE = "a2AsgFree01";
    private static final String V1 = "/api/v1/assignments";
    private static final String CUSTOM = "/api/custom/assignments";

    /** Each test's own ids, minted as the admin's tools mint them: a removed row's id is never saved again. */
    private final Map<String, String> ids = new java.util.HashMap<>();

    @BeforeEach
    void twoAssignmentsOneUsed() throws Exception {
        ids.put(USED, org.nmcpye.datarun.common.uidgenerate.CodeGenerator.nextUlid());
        ids.put(FREE, org.nmcpye.datarun.common.uidgenerate.CodeGenerator.nextUlid());
        assertThat(save("POST", V1, assignment(USED, TEAM_TWO, VILLAGE_2)).getStatus()).isEqualTo(200);
        assertThat(save("POST", V1, assignment(FREE, TEAM_TWO, VILLAGE_5)).getStatus()).isEqualTo(200);
        String submission = uid("agUsed");
        MockHttpServletResponse upload = upload(EDITOR, item(G3, submission, FORM_A, version("FORM_A.v1"), USED,
            ordinary(G3, submission, "first", "r1", "s1", 1)));
        assertThat(json.readTree(upload.getContentAsString(StandardCharsets.UTF_8)).path("created").toString())
            .isEqualTo("[\"" + submission + "\"]");
    }

    @AfterEach
    void removeTheAssignments() {
        inTransaction(() -> jdbc.update("DELETE FROM assignment WHERE uid IN (:uids)",
            Map.of("uids", List.of(USED, FREE))));
    }

    @Test
    void everyAdminSaveRefusesAUsedAssignmentsTeamOrOrgUnitChange() throws Exception {
        ObjectNode otherTeam = assignment(USED, TEAM_THREE, VILLAGE_2);
        ObjectNode otherVillage = assignment(USED, TEAM_TWO, VILLAGE_3);

        assertRefused(save("PUT", V1 + "/" + USED, otherTeam), "PUT");
        assertRefused(save("PUT", CUSTOM + "/" + USED, otherVillage), "PUT, custom");
        assertRefused(save("POST", V1, otherTeam), "POST");
        assertRefused(save("POST", V1 + "/return", otherVillage), "POST /return");
        ArrayNode bulk = json.createArrayNode().add(otherTeam);
        assertRefused(save("POST", V1 + "/bulk", bulk), "POST /bulk");

        assertThat(placement(USED)).isEqualTo(TEAM_TWO + " " + VILLAGE_2 + " " + ACTIVITY);
    }

    /** The submission counts though deleted: deleted submissions keep their assignment too. */
    @Test
    void aDeletedSubmissionStillCounts() throws Exception {
        String submission = jdbc.queryForObject("SELECT uid FROM data_submission WHERE assignment_uid = :uid",
            Map.of("uid", USED), String.class);
        assertThat(mvc.perform(delete("/api/v1/dataSubmission/" + submission)
            .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, ADMIN))).andReturn().getResponse()
            .getStatus()).isEqualTo(204);

        assertRefused(save("PUT", V1 + "/" + USED, assignment(USED, TEAM_THREE, VILLAGE_2)), "PUT");
    }

    @Test
    void aUsedAssignmentStillChangesItsFormsNameDayAndSoftDelete() throws Exception {
        ObjectNode changed = assignment(USED, TEAM_TWO, VILLAGE_2).put("name", "a2 renamed").put("startDay", 3);
        changed.set("forms", json.createArrayNode().add(FORM_A).add("a2FormXXXX1"));

        assertThat(save("PUT", V1 + "/" + USED, changed).getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT name || ' ' || start_day FROM assignment WHERE uid = :uid",
            Map.of("uid", USED), String.class)).isEqualTo("a2 renamed 3");

        assertThat(save("PUT", V1 + "/" + USED, assignment(USED, TEAM_TWO, VILLAGE_2).put("deleted", true))
            .getStatus()).as("soft delete").isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT deleted FROM assignment WHERE uid = :uid", Map.of("uid", USED),
            Boolean.class)).isTrue();
    }

    /**
     * Held before a go-live, an upload for the unused assignment can still be released, and so can it once discarded:
     * either keeps the assignment's team.
     */
    @Test
    void aHeldUploadThatCanStillBeReleasedCountsAsUse() throws Exception {
        goLiveRules.put(ACTIVITY, null, null, java.time.Instant.parse("2099-01-01T00:00:00Z"), null, "a2-test");
        String submission = uid("agHeld");
        upload(EDITOR, item(G3, submission, FORM_A, version("FORM_A.v1"), FREE,
            ordinary(G3, submission, "first", "r1", "s1", 1)));
        assertThat(jdbc.queryForObject("SELECT state || ' ' || reason FROM held_submission WHERE uid = :uid",
            Map.of("uid", submission), String.class)).isEqualTo("HELD BEFORE_GO_LIVE");

        assertRefused(save("PUT", V1 + "/" + FREE, assignment(FREE, TEAM_THREE, VILLAGE_5)), "held");

        ObjectNode discard = json.createObjectNode();
        discard.set("uids", json.createArrayNode().add(submission));
        assertThat(save("POST", "/api/v1/admin/heldSubmissions/discard", discard).getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT state FROM held_submission WHERE uid = :uid",
            Map.of("uid", submission), String.class)).isEqualTo("DISCARDED");
        assertRefused(save("PUT", V1 + "/" + FREE, assignment(FREE, TEAM_THREE, VILLAGE_5)), "discarded");
    }

    /** A practice upload is a training copy: it does not keep the assignment's team. */
    @Test
    void aPracticeUploadDoesNotCount() throws Exception {
        String submission = uid("agPractice");
        MockHttpServletResponse practice = mvc.perform(post(A2Payloads.BULK_PRACTICE)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, EDITOR))
                .header("X-App-Version", "6.1.2+57")
                .content(json.writeValueAsString(A2Payloads.body(item(G3, submission, FORM_A, version("FORM_A.v1"),
                    FREE, ordinary(G3, submission, "first", "r1", "s1", 1))))))
            .andReturn().getResponse();
        assertThat(practice.getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT reason FROM held_submission WHERE uid = :uid",
            Map.of("uid", submission), String.class)).isEqualTo("PRACTICE");

        assertThat(save("PUT", V1 + "/" + FREE, assignment(FREE, TEAM_THREE, VILLAGE_5)).getStatus()).isEqualTo(200);
        assertThat(placement(FREE)).isEqualTo(TEAM_THREE + " " + VILLAGE_5 + " " + ACTIVITY);
    }

    @Test
    void anAssignmentWithoutSubmissionsMayStillChangeItsTeam() throws Exception {
        assertThat(save("PUT", V1 + "/" + FREE, assignment(FREE, TEAM_THREE, VILLAGE_5)).getStatus())
            .isEqualTo(200);

        assertThat(placement(FREE)).isEqualTo(TEAM_THREE + " " + VILLAGE_5 + " " + ACTIVITY);
    }

    // ---------------------------------------------------------------- helpers

    private ObjectNode assignment(String uid, String team, String village) {
        ObjectNode assignment = json.createObjectNode()
            .put("id", ids.get(uid))
            .put("uid", uid)
            .put("name", "a2 assignment " + uid)
            .put("startDay", 1)
            .put("deleted", false);
        // References by id and uid, as the admin's tools send them: a create resolves them by id only.
        assignment.set("activity", reference("activity", ACTIVITY));
        assignment.set("team", reference("team", team));
        assignment.set("orgUnit", reference("org_unit", village));
        assignment.set("forms", json.createArrayNode().add(FORM_A));
        return assignment;
    }

    private ObjectNode reference(String table, String uid) {
        String id = jdbc.queryForObject("SELECT id FROM " + table + " WHERE uid = :uid", Map.of("uid", uid),
            String.class);
        return json.createObjectNode().put("id", id).put("uid", uid);
    }

    private MockHttpServletResponse save(String method, String path, JsonNode body) throws Exception {
        MockHttpServletRequestBuilder request = ("PUT".equals(method) ? put(path) : post(path))
            .contentType(MediaType.APPLICATION_JSON)
            .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, ADMIN))
            .content(json.writeValueAsString(body));
        return mvc.perform(request).andReturn().getResponse();
    }

    private MockHttpServletResponse upload(String login, A2Payloads.Item item) throws Exception {
        return mvc.perform(post(A2Payloads.BULK_VERSIONED)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, login))
                .header("X-App-Version", "6.1.2+57")
                .content(json.writeValueAsString(A2Payloads.body(item))))
            .andReturn().getResponse();
    }

    private void assertRefused(MockHttpServletResponse response, String route) throws Exception {
        assertThat(response.getStatus()).as(route).isEqualTo(400);
        var error = json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).at("/error");
        assertThat(error.at("/error_code").asText()).as(route).isEqualTo("E1124");
        assertThat(error.at("/message").asText()).as(route)
            .contains("left out of the request counts as a change")
            .contains("soft-delete this assignment and create one for that team")
            .contains("restore its deleted assignment instead");
    }

    private String placement(String uid) {
        return jdbc.queryForObject("""
                SELECT t.uid || ' ' || o.uid || ' ' || ac.uid
                FROM assignment a
                JOIN team t ON t.id = a.team_id
                JOIN org_unit o ON o.id = a.org_unit_id
                JOIN activity ac ON ac.id = a.activity_id
                WHERE a.uid = :uid""",
            Map.of("uid", uid), String.class);
    }
}
