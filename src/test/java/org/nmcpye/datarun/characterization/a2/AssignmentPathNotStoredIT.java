package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.common.uidgenerate.CodeGenerator;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ACTIVITY;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ADMIN;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FORM_A;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_TWO;
import static org.nmcpye.datarun.characterization.a2.A2Seed.VILLAGE_4;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * An assignment's stored path and level are deprecated (owner, 2026-11-30) and written by nothing: an admin save that
 * sends a path stores none, and an update leaves a value an older image stored as it was. The v1 payload's path and
 * level are computed from parent, not read from the columns.
 * Not a golden: it reads the database directly. Its assignment, of team two in village 4, is removed after the test.
 */
class AssignmentPathNotStoredIT extends A2GoldenSupport {

    private static final String UID = "a2AsgPath01";
    private final String id = CodeGenerator.nextUlid();

    @AfterEach
    void removeIt() {
        inTransaction(() -> jdbc.update("DELETE FROM assignment WHERE uid = :uid", Map.of("uid", UID)));
    }

    @Test
    void anAdminSaveWritesNoPathOrLevel() throws Exception {
        assertThat(save(post("/api/v1/assignments"), assignment(",sentPath,one")).getStatus()).isEqualTo(200);
        assertThat(stored()).as("created").isEqualTo("null null");

        inTransaction(() -> jdbc.update("UPDATE assignment SET path = ',olderImage', level = 1 WHERE uid = :uid",
            Map.of("uid", UID)));
        assertThat(save(put("/api/v1/assignments/" + UID), assignment(",sentPath,two")).getStatus()).isEqualTo(200);
        assertThat(stored()).as("updated: what an older image stored stays").isEqualTo(",olderImage 1");
    }

    private String stored() {
        return jdbc.queryForObject("SELECT coalesce(path, 'null') || ' ' || coalesce(level::text, 'null') "
            + "FROM assignment WHERE uid = :uid", Map.of("uid", UID), String.class);
    }

    private ObjectNode assignment(String path) {
        ObjectNode assignment = json.createObjectNode()
            .put("id", id)
            .put("uid", UID)
            .put("name", "a2 assignment " + UID)
            .put("startDay", 1)
            .put("deleted", false)
            .put("path", path)
            .put("level", 2);
        // References by id and uid, as the admin's tools send them: a create resolves them by id only.
        assignment.set("activity", reference("activity", ACTIVITY));
        assignment.set("team", reference("team", TEAM_TWO));
        assignment.set("orgUnit", reference("org_unit", VILLAGE_4));
        assignment.set("forms", json.createArrayNode().add(FORM_A));
        return assignment;
    }

    private ObjectNode reference(String table, String uid) {
        String referenceId = jdbc.queryForObject("SELECT id FROM " + table + " WHERE uid = :uid", Map.of("uid", uid),
            String.class);
        return json.createObjectNode().put("id", referenceId).put("uid", uid);
    }

    private MockHttpServletResponse save(MockHttpServletRequestBuilder request, ObjectNode body) throws Exception {
        return mvc.perform(request
                .contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, ADMIN))
                .content(json.writeValueAsString(body)))
            .andReturn().getResponse();
    }
}
