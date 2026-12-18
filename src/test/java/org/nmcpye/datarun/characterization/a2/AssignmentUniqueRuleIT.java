package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.common.uidgenerate.CodeGenerator;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ACTIVITY;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ADMIN;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FORM_A;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_ONE;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_THREE;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_TWO;
import static org.nmcpye.datarun.characterization.a2.A2Seed.VILLAGE_2;
import static org.nmcpye.datarun.characterization.a2.A2Seed.VILLAGE_3;
import static org.nmcpye.datarun.characterization.a2.A2Seed.VILLAGE_5;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * An admin save that breaks one of the assignment table's unique rules is refused with E1125 (400), which names the
 * rule, on every admin route that saves an assignment: {@code PUT /{uid}}, {@code POST}, {@code POST /bulk} and
 * {@code POST /return}, under {@code /api/v1} and {@code /api/custom}. Before, the save failed at its commit and
 * answered 500 (found on staging on 2026-12-08). The rules: {@code uc_assignment_activity_id}, one assignment for each
 * activity, org unit and team, soft-deleted ones included, and {@code assignment_code_key}, one for each code. In the
 * A2 seed team three has village 3 and team one a soft-deleted assignment there. Each test makes its own assignments
 * of team two and removes them after it.
 * Not a golden: it reads the database directly.
 */
class AssignmentUniqueRuleIT extends A2GoldenSupport {

    private static final String FREE = "a2AsgUniq01";
    private static final String CODED = "a2AsgUniq02";
    private static final String NEW = "a2AsgUniq03";
    private static final String CODE = "a2-unique-code";
    private static final String PLACEMENT_RULE = "uc_assignment_activity_id";
    private static final String CODE_RULE = "assignment_code_key";
    private static final String V1 = "/api/v1/assignments";
    private static final String CUSTOM = "/api/custom/assignments";

    /** Each test's own ids, minted as the admin's tools mint them: a removed row's id is never saved again. */
    private final Map<String, String> ids = new HashMap<>();

    @BeforeEach
    void twoAssignmentsOfTeamTwo() throws Exception {
        for (String uid : List.of(FREE, CODED, NEW)) {
            ids.put(uid, CodeGenerator.nextUlid());
        }
        assertThat(save("POST", V1, assignment(FREE, TEAM_TWO, VILLAGE_5)).getStatus()).isEqualTo(200);
        assertThat(save("POST", V1, assignment(CODED, TEAM_TWO, VILLAGE_3).put("code", CODE)).getStatus())
            .isEqualTo(200);
    }

    @AfterEach
    void removeTheAssignments() {
        inTransaction(() -> jdbc.update("DELETE FROM assignment WHERE uid IN (:uids)",
            Map.of("uids", List.of(FREE, CODED, NEW))));
    }

    @Test
    void aNewAssignmentInATakenPlacementIsRefusedOnEveryRoute() throws Exception {
        long before = assignments();
        ObjectNode taken = assignment(NEW, TEAM_THREE, VILLAGE_3);

        assertRefused(save("POST", V1, taken), "POST", PLACEMENT_RULE);
        assertRefused(save("POST", CUSTOM, taken), "POST, custom", PLACEMENT_RULE);
        assertRefused(save("POST", V1 + "/return", taken), "POST /return", PLACEMENT_RULE);
        assertRefused(save("POST", V1 + "/bulk", json.createArrayNode().add(taken)), "POST /bulk", PLACEMENT_RULE);

        assertThat(assignments()).as("nothing stored").isEqualTo(before);
    }

    /** A soft-deleted assignment keeps its placement: a new one for the same three is refused. */
    @Test
    void aSoftDeletedAssignmentsPlacementIsTaken() throws Exception {
        assertRefused(save("POST", V1, assignment(NEW, TEAM_ONE, VILLAGE_3)), "POST", PLACEMENT_RULE);

        assertThat(exists(NEW)).isFalse();
    }

    /** The 2026-12-08 case: an unused assignment, which may change its team, moved to a team the village already has. */
    @Test
    void movingAnAssignmentIntoATakenPlacementIsRefusedOnEveryRoute() throws Exception {
        ObjectNode moved = assignment(FREE, TEAM_THREE, VILLAGE_3);

        assertRefused(save("PUT", V1 + "/" + FREE, moved), "PUT", PLACEMENT_RULE);
        assertRefused(save("PUT", CUSTOM + "/" + FREE, moved), "PUT, custom", PLACEMENT_RULE);
        assertRefused(save("POST", V1, moved), "POST", PLACEMENT_RULE);
        assertRefused(save("POST", V1 + "/return", moved), "POST /return", PLACEMENT_RULE);
        assertRefused(save("POST", V1 + "/bulk", json.createArrayNode().add(moved)), "POST /bulk", PLACEMENT_RULE);

        assertThat(placement(FREE)).as("unchanged").isEqualTo(TEAM_TWO + " " + VILLAGE_5 + " " + ACTIVITY);
    }

    @Test
    void aTakenCodeIsRefusedOnCreateAndOnUpdate() throws Exception {
        assertRefused(save("POST", V1, assignment(NEW, TEAM_TWO, VILLAGE_2).put("code", CODE)), "POST, new",
            CODE_RULE);
        assertThat(exists(NEW)).isFalse();

        assertRefused(save("PUT", V1 + "/" + FREE, assignment(FREE, TEAM_TWO, VILLAGE_5).put("code", CODE)), "PUT",
            CODE_RULE);
        assertThat(jdbc.queryForObject("SELECT code FROM assignment WHERE uid = :uid", Map.of("uid", FREE),
            String.class)).as("unchanged").isNull();
    }

    /** A bulk stops at its first refused item, as at any other refusal: the items before it are saved. */
    @Test
    void aBulkStopsAtTheRefusedItem() throws Exception {
        ObjectNode renamed = assignment(FREE, TEAM_TWO, VILLAGE_5).put("name", "a2 renamed");
        ObjectNode taken = assignment(NEW, TEAM_THREE, VILLAGE_3);

        assertRefused(save("POST", V1 + "/bulk", json.createArrayNode().add(renamed).add(taken)), "POST /bulk",
            PLACEMENT_RULE);

        assertThat(jdbc.queryForObject("SELECT name FROM assignment WHERE uid = :uid", Map.of("uid", FREE),
            String.class)).isEqualTo("a2 renamed");
        assertThat(exists(NEW)).isFalse();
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

    private void assertRefused(MockHttpServletResponse response, String route, String rule) throws Exception {
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).as(route + ": " + body).isEqualTo(400);
        JsonNode error = json.readTree(body).at("/error");
        assertThat(error.at("/error_code").asText()).as(route).isEqualTo("E1125");
        assertThat(error.at("/message").asText()).as(route)
            .contains("unique rule `" + rule + "`")
            .contains("live or soft-deleted");
    }

    private long assignments() {
        return jdbc.queryForObject("SELECT count(*) FROM assignment", Map.of(), Long.class);
    }

    private boolean exists(String uid) {
        return jdbc.queryForObject("SELECT count(*) FROM assignment WHERE uid = :uid", Map.of("uid", uid),
            Long.class) > 0;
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
