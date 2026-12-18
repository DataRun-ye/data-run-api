package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ADMIN;
import static org.nmcpye.datarun.characterization.a2.A2Seed.EDITOR;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_2;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_3;
import static org.nmcpye.datarun.characterization.a2.ReadScopeSeed.GROUP_EDITOR;
import static org.nmcpye.datarun.characterization.a2.ReadScopeSeed.GROUP_OFF;
import static org.nmcpye.datarun.characterization.a2.ReadScopeSeed.GROUP_ONE;
import static org.nmcpye.datarun.characterization.a2.ReadScopeSeed.GROUP_ONE_ID;
import static org.nmcpye.datarun.characterization.a2.ReadScopeSeed.GROUP_TWO;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Every user group read route, on the v1 and the custom mapping, through the production filter chain with real tokens.
 * A group answers its members with their contact details. The list, {@code byLastModified} and the query route find a
 * non-administrator's own groups, those they are a member of ({@code UserGroupFilter}); the single read follows the
 * same rule, and outside it answers 404, as an unknown group does. The groups one's groups manage have their own list,
 * {@code /managed}, which answers 500 on develop already ({@code UserGroupRepositoryWithBagRelationshipsImpl} binds its
 * groups under another parameter name than its query's): outside this release, not pinned here. An administrator reads
 * any group. In {@link ReadScopeSeed}: group one holds field1 and field2, group two field3, a disabled group field1,
 * and the editor's group manages group one.
 */
class UserGroupReadScopeIT extends A2GoldenSupport {

    private static final List<String> MAPPINGS = List.of("/api/v1/userGroups", "/api/custom/userGroups");
    private static final List<String> GROUPS = List.of(GROUP_ONE, GROUP_TWO, GROUP_OFF, GROUP_EDITOR);

    @BeforeAll
    void seedGroups() {
        ReadScopeSeed.ensure(jdbc, transactionManager);
    }

    @Test
    void aMemberReadsTheirGroupByUidOrById() throws Exception {
        for (String mapping : MAPPINGS) {
            for (String id : List.of(GROUP_ONE, GROUP_ONE_ID)) {
                MockHttpServletResponse response = read(get(mapping + "/" + id), FIELD_2);

                assertThat(response.getStatus()).as(mapping + " " + id).isEqualTo(200);
                assertThat(body(response).path("uid").asText()).isEqualTo(GROUP_ONE);
            }
        }
    }

    /** Outside the scope the answer is the unknown group's: nothing in it tells the group exists or who is in it. */
    @Test
    void aGroupOutsideTheScopeIsNotFoundAsAnUnknownOneIs() throws Exception {
        for (String mapping : MAPPINGS) {
            MockHttpServletResponse response = read(get(mapping + "/" + GROUP_TWO), FIELD_1);
            MockHttpServletResponse unknown = read(get(mapping + "/a2Unknown01"), FIELD_1);

            assertThat(response.getStatus()).as(mapping).isEqualTo(404);
            assertThat(unknown.getStatus()).isEqualTo(404);
            assertThat(response.getContentAsString(StandardCharsets.UTF_8).replace(GROUP_TWO, "<id>"))
                .isEqualTo(unknown.getContentAsString(StandardCharsets.UTF_8).replace("a2Unknown01", "<id>"));
            assertThat(statusOf(get(mapping + "/" + GROUP_ONE), FIELD_3)).as(mapping).isEqualTo(404);
            assertThat(statusOf(get(mapping + "/" + GROUP_ONE), EDITOR)).as(mapping + " a managed group")
                .isEqualTo(404);
        }
    }

    @Test
    void anAdministratorReadsAnyGroup() throws Exception {
        for (String mapping : MAPPINGS) {
            for (String group : GROUPS) {
                MockHttpServletResponse response = read(get(mapping + "/" + group), ADMIN);

                assertThat(response.getStatus()).as(mapping + " " + group).isEqualTo(200);
                assertThat(body(response).path("uid").asText()).isEqualTo(group);
            }
        }
    }

    @Test
    void theListByLastModifiedAndTheQueryRouteFindOnlyTheUsersGroups() throws Exception {
        for (String mapping : MAPPINGS) {
            assertThat(uids(body(read(get(mapping).param("paged", "false"), FIELD_1)))).as(mapping)
                .containsExactly(GROUP_ONE);
            assertThat(uids(body(read(get(mapping).param("paged", "false").param("includeDisabled", "true"),
                FIELD_1)))).as(mapping + " with disabled groups").containsExactlyInAnyOrder(GROUP_ONE, GROUP_OFF);
            assertThat(uids(body(read(get(mapping + "/byLastModified").param("paged", "false"), FIELD_3))))
                .as(mapping + " byLastModified").containsExactly(GROUP_TWO);
            assertThat(uids(body(read(query(mapping, null), FIELD_1)))).as(mapping).containsExactly(GROUP_ONE);
            assertThat(uids(body(read(query(mapping, "{\"uid\": {\"$eq\": \"" + GROUP_TWO + "\"}}"), FIELD_1))))
                .as("a filter never widens the scope").isEmpty();
        }
    }

    /** For every user and every seeded group, the single read finds it exactly when the list, disabled included, does. */
    @Test
    void theSingleReadFindsExactlyWhatTheListFinds() throws Exception {
        for (String mapping : MAPPINGS) {
            for (String login : List.of(FIELD_1, FIELD_2, FIELD_3, EDITOR)) {
                List<String> listed = uids(body(read(get(mapping).param("paged", "false")
                    .param("includeDisabled", "true"), login)));
                for (String group : GROUPS) {
                    assertThat(statusOf(get(mapping + "/" + group), login)).as(mapping + " " + login + " " + group)
                        .isEqualTo(listed.contains(group) ? 200 : 404);
                }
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

    /** The group uids of a paged answer, or of a plain array ({@code byLastModified}), the seeded ones only. */
    private static List<String> uids(JsonNode page) {
        List<String> uids = new ArrayList<>();
        (page.isArray() ? page : page.path("userGroups")).forEach(group -> {
            if (group.path("uid").asText().startsWith("a2")) {
                uids.add(group.path("uid").asText());
            }
        });
        return uids;
    }
}
