package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T1_V1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FORM_A;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FORM_R;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * An assignment whose forms are NULL, listed to an app before 6.0.2 (no {@code referenceVersion}) on a page that
 * carries a Reference form. No such row exists today: the admin API always stores a list. Its accessible forms are the
 * empty set {@code AssignmentFormAccessService} returns for no forms, which is immutable, and the Reference gate used
 * to remove the page's Reference forms from each assignment's set in place, so the listing answered 500. The gate now
 * gives a response a filtered copy of its own and changes no set it was given.
 *
 * <p>Not a golden: it adds a row the seed does not have, team one's assignment in the district, and reads the answer
 * directly.</p>
 */
class AssignmentWithoutFormsIT extends A2GoldenSupport {

    private static final String NO_FORMS = "a2AsgNoFrm1";

    @BeforeEach
    void anAssignmentOfTeamOneWithoutForms() {
        inTransaction(() -> jdbc.update("""
                INSERT INTO assignment (id, uid, team_id, activity_id, org_unit_id, forms, deleted, created_by)
                VALUES ('a2-asg-noforms', :uid, 'a2-team-one', 'a2-activity', 'a2-ou-district', NULL, false,
                        'a2-test')""",
            Map.of("uid", NO_FORMS)));
    }

    @AfterEach
    void removeIt() {
        inTransaction(() -> jdbc.update("DELETE FROM assignment WHERE uid = :uid", Map.of("uid", NO_FORMS)));
    }

    @Test
    void anOldAppListsAnAssignmentWithoutFormsBesideAReferenceForm() throws Exception {
        MockHttpServletResponse response = mvc.perform(get("/api/v1/assignments/forms?paged=false")
                .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, FIELD_1)))
            .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(200);
        JsonNode assignments = json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).path("assignments");
        assertThat(formsOf(assignments, NO_FORMS)).as("the assignment without forms").isEmpty();
        assertThat(formsOf(assignments, ASSIGN_T1_V1)).as("an assignment with a Reference form")
            .contains(FORM_A).doesNotContain(FORM_R);
        assertThat(assignments.findValuesAsText("form")).as("no Reference form for an old app")
            .doesNotContain(FORM_R);
    }

    /**
     * The forms an assignment of the answer is listed with; fails when the answer does not list it. The v1 payload
     * names an assignment by its uid, under {@code id}.
     */
    private static List<String> formsOf(JsonNode assignments, String uid) {
        for (JsonNode assignment : assignments) {
            if (uid.equals(assignment.path("id").asText())) {
                List<String> forms = new ArrayList<>();
                assignment.path("accessibleForms").forEach(form -> forms.add(form.path("form").asText()));
                return forms;
            }
        }
        throw new AssertionError("The answer does not list assignment " + uid + ": " + assignments);
    }
}
