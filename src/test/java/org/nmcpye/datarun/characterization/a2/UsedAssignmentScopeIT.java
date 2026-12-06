package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.config.SqlTestContainer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.JdbcDatabaseContainer;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.MountableFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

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
 * An assignment any submission was ever made under (at any revision: live or deleted, or moved away since), or any
 * upload held for it that can still be released, keeps its team, org unit and activity (E1124), on every admin route that saves an assignment: {@code PUT /{uid}},
 * {@code POST}, {@code POST /bulk} and {@code POST /return}, under {@code /api/v1} and {@code /api/custom}. Its forms,
 * name, day and soft delete still change; an assignment without submissions, or with practice uploads only, may still
 * change its team. Integrity check 13 counts a move the guard cannot see, made with SQL. Two assignments of team two
 * are made for each test and removed after it.
 * Not a golden: it reads the database directly.
 */
class UsedAssignmentScopeIT extends A2GoldenSupport {

    private static final String USED = "a2AsgUsed01";
    private static final String FREE = "a2AsgFree01";
    private static final String V1 = "/api/v1/assignments";
    private static final String CUSTOM = "/api/custom/assignments";

    @Autowired
    private SqlTestContainer database;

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

    /**
     * A submission ever made under the assignment counts, at any revision: one a re-send has since moved to another
     * assignment still keeps the team, org unit and activity of the one it was made under, as its history shows them.
     */
    @Test
    void aSubmissionMovedAwayByAReSendStillCounts() throws Exception {
        String submission = jdbc.queryForObject("SELECT uid FROM data_submission WHERE assignment_uid = :uid",
            Map.of("uid", USED), String.class);
        MockHttpServletResponse moved = upload(EDITOR, item(G3, submission, FORM_A, version("FORM_A.v1"), FREE,
            ordinary(G3, submission, "first", "r1", "s1", 1)));
        assertThat(json.readTree(moved.getContentAsString(StandardCharsets.UTF_8)).path("updated").toString())
            .isEqualTo("[\"" + submission + "\"]");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM data_submission WHERE assignment_uid = :uid",
            Map.of("uid", USED), Long.class)).as("no submission is under it now").isZero();

        assertRefused(save("PUT", V1 + "/" + USED, assignment(USED, TEAM_THREE, VILLAGE_2)), "PUT");
        assertThat(placement(USED)).isEqualTo(TEAM_TWO + " " + VILLAGE_2 + " " + ACTIVITY);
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

    /**
     * A move made with SQL outside the API, which the guard cannot see, shows in integrity check 13: the submission
     * under the moved assignment counts in 13a and in the line for what moved. The database is shared with other
     * tests, so the lines are measured as differences.
     */
    @Test
    void integrityCheck13CountsAMoveMadeWithSql() throws Exception {
        Map<String, Long> before = integrityCheck13();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM data_submission WHERE assignment_uid = :uid",
            Map.of("uid", USED), Long.class)).isEqualTo(1);

        inTransaction(() -> jdbc.update(
            "UPDATE assignment SET team_id = (SELECT id FROM team WHERE uid = :team) WHERE uid = :uid",
            Map.of("team", TEAM_THREE, "uid", USED)));

        Map<String, Long> after = integrityCheck13();
        assertThat(after.get("13a") - before.get("13a")).as("13a").isEqualTo(1);
        assertThat(after.get("13b") - before.get("13b")).as("13b, team").isEqualTo(1);
        assertThat(after.get("13c") - before.get("13c")).as("13c, org unit").isZero();
        assertThat(after.get("13d") - before.get("13d")).as("13d, activity").isZero();
        assertThat(after.get("13e") - before.get("13e")).as("13e").isZero();
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Integrity check 13, run with psql in the test database's container the way {@code scripts/integrity/check.sh}
     * runs it: in the transaction {@code begin-read-only.sql} opens, under its limits, as {@code pg_read_all_data}.
     */
    private Map<String, Long> integrityCheck13() throws Exception {
        JdbcDatabaseContainer<?> container = database.getTestContainer();
        Path sql = Path.of("scripts", "integrity", "sql");
        for (String file : List.of("begin-read-only.sql", "13-assignment-copies.sql")) {
            container.copyFileToContainer(MountableFile.forHostPath(sql.resolve(file)), "/tmp/" + file);
        }
        container.copyFileToContainer(Transferable.of("""
            \\set ON_ERROR_STOP 1
            \\i /tmp/begin-read-only.sql
            \\i /tmp/13-assignment-copies.sql
            ROLLBACK;
            """), "/tmp/check-13.sql");
        var result = container.execInContainer("psql", "-X", "-q", "-A", "-t", "-v", "ON_ERROR_STOP=1",
            "-U", container.getUsername(), "-d", container.getDatabaseName(), "-f", "/tmp/check-13.sql");
        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
        Map<String, Long> lines = new TreeMap<>();
        for (String line : result.getStdout().split("\n")) {
            String[] cells = line.split("\\|", -1);
            if (cells.length >= 3 && cells[0].matches("13[a-z]")) {
                lines.put(cells[0], Long.parseLong(cells[1]));
            }
        }
        assertThat(lines).containsOnlyKeys("13a", "13b", "13c", "13d", "13e");
        return lines;
    }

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
