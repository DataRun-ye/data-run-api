package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T1_V1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T1_V2;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FORM_A;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FORM_R;
import static org.nmcpye.datarun.characterization.a2.A2Seed.NO_TEAM;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_ONE;
import static org.nmcpye.datarun.characterization.a2.A2Seed.version;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The reads of the phone's sync for a signed-in user whose scope is empty: the user's only team is in a disabled
 * activity (production, December 2026: ITN 2026 disabled before its go-live), or the user has no team. Each read
 * answers 200 and an empty list, with the fields a user with a scope gets on the same route and the values of an
 * unpaged page of no rows ({@link #UNPAGED_EMPTY}); the app settings and the profile answer as for anyone. Until
 * 6.5.13 {@code assignments/forms} answered 403, which app 6.1.3 shows as a sync not completed. Writes still refuse
 * such a user, 403. A user with a team reads as before.
 *
 * <p>The routes are those apps 6.1.3 (`release/6.1.3`: {@code SyncManager}, {@code AppSettingsReader} and the
 * session's datasources) and 6.1.2 ({@code v6.1.2}: also projects, org unit levels, form permissions and
 * {@code referenceVersion=1}) call in a sync, and the profile they read at sign-in. Not a golden: it adds a disabled
 * activity, its team, an assignment of that team and the team's user beside the A2 seed, and removes them after.</p>
 */
class EmptyScopeSyncReadsIT extends A2GoldenSupport {

    /** The only team of this user is in a disabled activity. */
    private static final String OFF_SCOPE = "a2-offscope";
    private static final String OFF_ASSIGNMENT = "a2AssignOff";

    /**
     * The fields beside the list of an unpaged page of no rows: the empty-scope answer of every list read but
     * {@code assignments/forms} through 6.5.12, unchanged.
     */
    private static final JsonNode UNPAGED_EMPTY = new ObjectMapper().createObjectNode()
        .put("paged", false).put("page", 0).put("totalPages", 1).put("totalElements", 0).put("size", 0);

    /** Each sync read, by its path, with the key of its list (null: an object, not a list). */
    private static final Map<String, String> SYNC_READS = syncReads();

    private static Map<String, String> syncReads() {
        Map<String, String> reads = new LinkedHashMap<>();
        reads.put("/api/v1/appSettings", null);
        reads.put("/api/v1/myDetails", null);
        reads.put("/api/v1/activities?paged=false", "activities");
        reads.put("/api/v1/orgUnits?paged=false", "orgUnits");
        reads.put("/api/v1/optionSets?paged=false", "optionSets");
        reads.put("/api/v1/formTemplates?paged=false", "formTemplates");
        reads.put("/api/v1/formTemplateVersions?paged=false", "formTemplateVersions");
        reads.put("/api/v1/teams?paged=false", "teams");
        reads.put("/api/v1/assignments?paged=false", "assignments");
        reads.put("/api/v1/assignments/forms?paged=false&referenceVersion=2", "assignments");
        reads.put("/api/v1/assignments/forms?paged=false&referenceVersion=1", "assignments");
        reads.put("/api/v1/projects?paged=false", "projects");
        reads.put("/api/v1/ouLevels?paged=false", "ouLevels");
        reads.put("/api/v1/formPermissions", "formPermissions");
        return reads;
    }

    /** Removes first what a killed run may have left: the test database outlives a run. */
    @BeforeAll
    void aUserWhoseOnlyTeamIsInADisabledActivity() {
        removeThem();
        inTransaction(() -> {
            jdbc.update("""
                INSERT INTO activity (id, uid, name, project_id, disabled, created_by)
                VALUES ('a2-activity-off', 'a2ActivOff1', 'a2 disabled activity', 'a2-project', true, 'a2-seed')""",
                Map.of());
            jdbc.update("""
                INSERT INTO team (id, uid, code, name, activity_id, disabled, form_permissions, created_by)
                VALUES ('a2-team-off', 'a2TeamOff01', 'A2TOFF', 'a2 team off', 'a2-activity-off', false,
                        CAST(:grants AS jsonb), 'a2-seed')""",
                Map.of("grants", A2Seed.TEAM_ONE_GRANTS));
            jdbc.update("""
                INSERT INTO app_user (id, uid, login, password_hash, activated, lang_key, created_by)
                SELECT 'a2-user-offscope', 'a2UserOff01', :login, password_hash, true, 'en', 'a2-seed'
                FROM app_user WHERE id = 'a2-user-field1'""",
                Map.of("login", OFF_SCOPE));
            jdbc.update("""
                INSERT INTO app_user_authority (user_id, authority_name) VALUES ('a2-user-offscope', 'ROLE_USER')""",
                Map.of());
            jdbc.update("INSERT INTO team_user (team_id, user_id) VALUES ('a2-team-off', 'a2-user-offscope')", Map.of());
            jdbc.update("""
                INSERT INTO assignment (id, uid, team_id, activity_id, org_unit_id, forms, deleted, created_by)
                VALUES ('a2-asg-off', :uid, 'a2-team-off', 'a2-activity-off', 'a2-ou-v1', CAST(:forms AS jsonb),
                        false, 'a2-seed')""",
                new MapSqlParameterSource().addValue("uid", OFF_ASSIGNMENT)
                    .addValue("forms", "[\"" + FORM_A + "\",\"" + FORM_R + "\"]"));
        });
    }

    @AfterAll
    void removeThem() {
        inTransaction(() -> {
            jdbc.update("DELETE FROM assignment WHERE id = 'a2-asg-off'", Map.of());
            jdbc.update("DELETE FROM team_user WHERE team_id = 'a2-team-off'", Map.of());
            jdbc.update("DELETE FROM app_user_authority WHERE user_id = 'a2-user-offscope'", Map.of());
            jdbc.update("DELETE FROM app_user WHERE id = 'a2-user-offscope'", Map.of());
            jdbc.update("DELETE FROM team WHERE id = 'a2-team-off'", Map.of());
            jdbc.update("DELETE FROM activity WHERE id = 'a2-activity-off'", Map.of());
        });
    }

    @Test
    void everySyncReadAnswersAnEmptyScope200AndAnEmptyList() throws Exception {
        List<String> failures = new ArrayList<>();
        for (String login : List.of(OFF_SCOPE, NO_TEAM)) {
            for (Map.Entry<String, String> read : SYNC_READS.entrySet()) {
                MockHttpServletResponse response = as(get(read.getKey()), login);
                if (response.getStatus() != 200) {
                    failures.add(login + " " + read.getKey() + ": " + response.getStatus());
                    continue;
                }
                String listKey = read.getValue();
                if (listKey != null) {
                    JsonNode answer = body(response);
                    JsonNode list = answer.path(listKey);
                    if (!list.isArray() || !list.isEmpty()) {
                        failures.add(login + " " + read.getKey() + ": " + listKey + " is " + list);
                    }
                    ObjectNode envelope = answer.deepCopy();
                    envelope.remove(listKey);
                    if (!envelope.equals(UNPAGED_EMPTY)) {
                        failures.add(login + " " + read.getKey() + ": " + envelope);
                    }
                }
            }
        }
        assertThat(failures).isEmpty();
    }

    /** The same fields, the list under the same key, as the answer to a user with a team on the same route. */
    @Test
    void eachEmptyAnswerHasTheShapeAUserWithATeamGets() throws Exception {
        for (Map.Entry<String, String> read : SYNC_READS.entrySet()) {
            if (read.getValue() == null) {
                continue;
            }
            Set<String> withTeam = fields(body(as(get(read.getKey()), FIELD_1)));
            for (String login : List.of(OFF_SCOPE, NO_TEAM)) {
                assertThat(fields(body(as(get(read.getKey()), login)))).as(login + " " + read.getKey())
                    .isEqualTo(withTeam)
                    .contains(read.getValue());
            }
        }
    }

    /** The disabled activity's assignment, with a team grant on both its forms, is not in the scope. */
    @Test
    void theAssignmentOfTheDisabledActivityIsNotListed() throws Exception {
        JsonNode admin = body(as(get("/api/v1/assignments?paged=false&includeDisabled=true"), A2Seed.ADMIN));
        assertThat(listed(admin, "assignments", "uid")).as("it exists").contains(OFF_ASSIGNMENT);

        assertThat(listed(body(as(get("/api/v1/assignments/forms?paged=false&referenceVersion=2"), OFF_SCOPE)),
            "assignments", "id")).isEmpty();
    }

    @Test
    void aUserWithATeamReadsAsBefore() throws Exception {
        JsonNode forms = body(as(get("/api/v1/assignments/forms?paged=false&referenceVersion=2"), FIELD_1));
        assertThat(listed(forms, "assignments", "id")).contains(ASSIGN_T1_V1, ASSIGN_T1_V2)
            .doesNotContain(OFF_ASSIGNMENT);
        assertThat(forms.path("assignments").findValuesAsText("form")).contains(FORM_A, FORM_R);
        assertThat(listed(body(as(get("/api/v1/teams?paged=false"), FIELD_1)), "teams", "uid"))
            .containsExactly(TEAM_ONE);
        assertThat(listed(body(as(get("/api/v1/activities?paged=false"), FIELD_1)), "activities", "uid"))
            .contains(A2Seed.ACTIVITY).doesNotContain("a2ActivOff1");
    }

    /** Uploads, generic writes and an administrator's route still refuse a user whose scope is empty. */
    @Test
    void writesStillRefuseAnEmptyScope() throws Exception {
        String upload = """
            [{"uid": "a2OffWrite1", "form": "%s", "formVersion": "%s", "assignment": "%s", "deleted": false,
              "startEntryTime": "2026-12-22T07:00:00.000Z", "finishedEntryTime": "2026-12-22T07:04:00.000Z",
              "formData": {}}]""".formatted(FORM_A, version("FORM_A.v1"), OFF_ASSIGNMENT);
        for (String login : List.of(OFF_SCOPE, NO_TEAM)) {
            assertThat(as(post("/api/v1/dataSubmission/bulk").param("referenceVersion", "1")
                .contentType(MediaType.APPLICATION_JSON).content(upload), login).getStatus())
                .as(login + " versioned upload").isEqualTo(403);
            assertThat(as(post("/api/v1/dataSubmission/bulk")
                .contentType(MediaType.APPLICATION_JSON).content(upload), login).getStatus())
                .as(login + " legacy upload").isEqualTo(403);
            assertThat(as(post("/api/v1/teams/bulk").contentType(MediaType.APPLICATION_JSON)
                .content("[{\"id\": \"a2-team-offwrite\", \"uid\": \"a2OffTeam01\", \"name\": \"a2 off write\"}]"),
                login).getStatus())
                .as(login + " generic write").isEqualTo(403);
            assertThat(as(get("/api/v1/dataFormTemplates?paged=false"), login).getStatus())
                .as(login + " the authoring list").isEqualTo(403);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM data_submission WHERE uid = 'a2OffWrite1'",
            Map.of(), Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM team WHERE uid = 'a2OffTeam01'",
            Map.of(), Integer.class)).isZero();
    }

    /**
     * The household list of an assignment outside the scope answers 403 to every user, an empty scope included,
     * as before. The apps ask it only for the assignments their last {@code assignments/forms} answer granted a
     * household-list form on, so once that answer is empty they stop asking.
     */
    @Test
    void theHouseholdListOfAnAssignmentOutsideTheScopeIsStillRefused() throws Exception {
        for (String login : List.of(OFF_SCOPE, NO_TEAM, FIELD_1)) {
            assertThat(as(get("/api/v1/assignments/" + OFF_ASSIGNMENT + "/referenceEntries?page=0&size=500"), login)
                .getStatus()).as(login).isEqualTo(403);
        }
    }

    // ---------------------------------------------------------------- fixture

    private MockHttpServletResponse as(MockHttpServletRequestBuilder request, String login) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + A2Tokens.token(jwtKey, login)))
            .andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(200);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    /** The given field of each item of the answer's list, the items' own and not their nested objects'. */
    private static List<String> listed(JsonNode answer, String listKey, String field) {
        List<String> values = new ArrayList<>();
        answer.path(listKey).forEach(item -> values.add(item.path(field).asText()));
        return values;
    }

    private static Set<String> fields(JsonNode answer) {
        Set<String> fields = new TreeSet<>();
        for (Iterator<String> names = answer.fieldNames(); names.hasNext(); ) {
            fields.add(names.next());
        }
        return fields;
    }
}
