package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ADMIN;
import static org.nmcpye.datarun.characterization.a2.A2Seed.EDITOR;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_3;
import static org.nmcpye.datarun.characterization.a2.A2Seed.NO_TEAM;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_FIVE;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_ONE;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_THREE;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_TWO;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Every team read route, on the v1 and the custom mapping, through the production filter chain with real tokens. The
 * list, {@code byLastModified} and the query route find a non-administrator's own teams ({@code TeamFilter}); the
 * single read follows the same rule, and outside it answers 404, as an unknown team does. The teams a supervisor's team
 * manages come from their own list, {@code /managed}, and are not read one by one. An administrator reads any team. In
 * the A2 seed field1 belongs to team one, the editor to team two, which manages team one. Not a golden: it reuses the
 * A2 seed.
 */
class TeamReadScopeIT extends A2GoldenSupport {

    private static final List<String> MAPPINGS = List.of("/api/v1/teams", "/api/custom/teams");
    /** Team three's internal id, beside its uid: the single read finds a team by either. */
    private static final String TEAM_THREE_ID = "a2-team-three";

    @Test
    void aUserReadsTheirOwnTeam() throws Exception {
        for (String mapping : MAPPINGS) {
            MockHttpServletResponse response = read(get(mapping + "/" + TEAM_ONE), FIELD_1);

            assertThat(response.getStatus()).as(mapping).isEqualTo(200);
            assertThat(body(response).path("uid").asText()).as(mapping).isEqualTo(TEAM_ONE);
        }
    }

    /** A team the supervisor's team manages is in the managed list, not the list: not read by id (b5fae645 did). */
    @Test
    void aSupervisorReadsTheirOwnTeamAndListsTheTeamsTheyManage() throws Exception {
        for (String mapping : MAPPINGS) {
            MockHttpServletResponse own = read(get(mapping + "/" + TEAM_TWO), EDITOR);
            assertThat(own.getStatus()).as(mapping).isEqualTo(200);
            assertThat(body(own).path("uid").asText()).as(mapping).isEqualTo(TEAM_TWO);

            assertThat(statusOf(get(mapping + "/" + TEAM_ONE), EDITOR)).as(mapping + " a managed team").isEqualTo(404);
            assertThat(uids(body(read(get(mapping + "/managed").param("paged", "false"), EDITOR)))).as(mapping)
                .containsExactly(TEAM_ONE);
        }
    }

    /** Outside the scope the answer is the unknown team's: nothing in it tells the team exists or who is in it. */
    @Test
    void aTeamOutsideTheScopeIsNotFoundByUidOrById() throws Exception {
        for (String mapping : MAPPINGS) {
            for (String id : List.of(TEAM_THREE, TEAM_THREE_ID)) {
                MockHttpServletResponse response = read(get(mapping + "/" + id), FIELD_1);

                assertThat(response.getStatus()).as(mapping + " " + id).isEqualTo(404);
                MockHttpServletResponse unknown = read(get(mapping + "/a2Unknown01"), FIELD_1);
                assertThat(unknown.getStatus()).isEqualTo(404);
                assertThat(response.getContentAsString(StandardCharsets.UTF_8).replace(id, "<id>"))
                    .as("the answer an unknown team gets, but for the path it echoes")
                    .isEqualTo(unknown.getContentAsString(StandardCharsets.UTF_8).replace("a2Unknown01", "<id>"));
            }
            assertThat(statusOf(get(mapping + "/" + TEAM_FIVE), EDITOR))
                .as("a supervisor outside the teams he manages").isEqualTo(404);
            assertThat(statusOf(get(mapping + "/" + TEAM_TWO), FIELD_1))
                .as("the team that manages one's own").isEqualTo(404);
        }
    }

    @Test
    void anAdministratorReadsAnyTeam() throws Exception {
        for (String mapping : MAPPINGS) {
            for (String team : List.of(TEAM_ONE, TEAM_THREE, TEAM_FIVE)) {
                MockHttpServletResponse response = read(get(mapping + "/" + team), ADMIN);

                assertThat(response.getStatus()).as(mapping + " " + team).isEqualTo(200);
                assertThat(body(response).path("uid").asText()).isEqualTo(team);
            }
        }
    }

    /** The list and the query route were scoped already, to the user's own teams; they stay so. */
    @Test
    void theListAndTheQueryRouteFindOnlyTheUsersOwnTeams() throws Exception {
        for (String mapping : MAPPINGS) {
            assertThat(uids(body(read(get(mapping).param("paged", "false"), FIELD_1)))).as(mapping)
                .containsExactly(TEAM_ONE);
            assertThat(uids(body(read(query(mapping, null), FIELD_1)))).as(mapping).containsExactly(TEAM_ONE);
            assertThat(uids(body(read(query(mapping, "{\"uid\": {\"$eq\": \"" + TEAM_THREE + "\"}}"), FIELD_1))))
                .as("a filter never widens the scope").isEmpty();
            assertThat(uids(body(read(query(mapping, "{\"uid\": {\"$eq\": \"" + TEAM_THREE + "\"}}"), ADMIN))))
                .as("an administrator").containsExactly(TEAM_THREE);
        }
    }

    /**
     * byLastModified, the list by modification time, finds the user's own teams too. It needs every team it lists to
     * have a modification time, as a save through the API gives one ({@code BaseReadResource.getStream} fails on a
     * row without), so the A2 teams get one for this test, and lose it after.
     */
    @Test
    void byLastModifiedFindsOnlyTheUsersOwnTeams() throws Exception {
        List<String> teams = List.of(TEAM_ONE, TEAM_TWO, TEAM_THREE, A2Seed.TEAM_FOUR, TEAM_FIVE);
        inTransaction(() -> jdbc.update("UPDATE team SET last_modified_date = now() WHERE uid IN (:teams)",
            Map.of("teams", teams)));
        try {
            for (String mapping : MAPPINGS) {
                assertThat(uids(body(read(get(mapping + "/byLastModified").param("paged", "false"), EDITOR))))
                    .as(mapping).containsExactly(TEAM_TWO);
                assertThat(uids(body(read(get(mapping + "/byLastModified").param("paged", "false"), FIELD_3))))
                    .as(mapping).containsExactly(TEAM_THREE);
            }
        } finally {
            inTransaction(() -> jdbc.update("UPDATE team SET last_modified_date = NULL WHERE uid IN (:teams)",
                Map.of("teams", teams)));
        }
    }

    @Test
    void theManagedListFindsOnlyTheTeamsOneOfTheUsersTeamsManages() throws Exception {
        for (String mapping : MAPPINGS) {
            assertThat(uids(body(read(get(mapping + "/managed").param("paged", "false"), FIELD_1)))).as(mapping)
                .isEmpty();
            assertThat(uids(body(read(get(mapping + "/managed").param("paged", "false"), EDITOR)))).as(mapping)
                .containsExactly(TEAM_ONE);
        }
    }

    /**
     * For every user and every A2 team, the single read finds the team exactly when the list, with disabled teams
     * included, holds it; otherwise it answers 404. A user without a team has no resource access: 403.
     */
    @Test
    void theSingleReadFindsExactlyWhatTheListFinds() throws Exception {
        List<String> teams = List.of(TEAM_ONE, TEAM_TWO, TEAM_THREE, A2Seed.TEAM_FOUR, TEAM_FIVE);
        for (String mapping : MAPPINGS) {
            for (String login : List.of(FIELD_1, EDITOR, FIELD_3)) {
                List<String> listed = uids(body(read(get(mapping).param("paged", "false")
                    .param("includeDisabled", "true"), login)));
                for (String team : teams) {
                    assertThat(statusOf(get(mapping + "/" + team), login)).as(mapping + " " + login + " " + team)
                        .isEqualTo(listed.contains(team) ? 200 : 404);
                }
            }
            for (String team : teams) {
                assertThat(statusOf(get(mapping + "/" + team), NO_TEAM)).as(mapping + " " + team).isEqualTo(403);
            }
        }
    }

    // ---------------------------------------------------------------- fixture

    private static MockHttpServletRequestBuilder query(String mapping, String filter) {
        MockHttpServletRequestBuilder request = post(mapping + "/query").param("paged", "false")
            .contentType(MediaType.APPLICATION_JSON);
        return filter == null ? request : request.content(filter);
    }

    private MockHttpServletResponse read(MockHttpServletRequestBuilder request, String login) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + A2Tokens.token(jwtKey, login)))
            .andReturn().getResponse();
    }

    private int statusOf(MockHttpServletRequestBuilder request, String login) throws Exception {
        return read(request, login).getStatus();
    }

    private JsonNode body(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(200);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    /** The team uids of a paged answer, or of a plain array ({@code byLastModified}), A2's only. */
    private static List<String> uids(JsonNode page) {
        List<String> uids = new ArrayList<>();
        (page.isArray() ? page : page.path("teams")).forEach(team -> {
            if (team.path("uid").asText().startsWith("a2")) {
                uids.add(team.path("uid").asText());
            }
        });
        return uids;
    }
}
