package org.nmcpye.datarun.web.rest.postgres.assignment;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.jpa.assignment.dto.AssignmentWithAccessDto;
import org.nmcpye.datarun.jpa.assignment.repository.AssignmentRepository;
import org.nmcpye.datarun.jpa.assignment.service.AssignmentService;
import org.nmcpye.datarun.security.CurrentUserDetails;
import org.nmcpye.datarun.security.authorization.ResourceApiAuthorization;
import org.nmcpye.datarun.web.rest.errors.ExceptionTranslator;
import org.springframework.data.domain.PageImpl;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The assignment reads of the phone's sync, {@code GET /assignments} and {@code GET /assignments/forms}, for a
 * signed-in user whose scope is empty (no enabled team of an enabled activity, as when the user's only activity is
 * disabled): 200 and an empty list, in the paging the request asked for, without a query. Until 6.5.13
 * {@code assignments/forms} answered such a user 403, which app 6.1.3 shows as a sync not completed. A user with a
 * team gets the service's answer.
 */
class AssignmentEmptyScopeReadTest {

    private AssignmentService assignments;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        assignments = mock(AssignmentService.class);
        AssignmentResource resource = new AssignmentResource(assignments, mock(AssignmentRepository.class));
        ReflectionTestUtils.setField(resource, "resourceApiAuthorization", new ResourceApiAuthorization());
        mvc = MockMvcBuilders.standaloneSetup(resource)
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .setControllerAdvice(new ExceptionTranslator(new MockEnvironment()))
            .build();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void anEmptyScopeListsNoAssignmentFormsWithoutAQuery() throws Exception {
        signedInWithTeams(Set.of());

        for (String referenceVersion : List.of("1", "2")) {
            mvc.perform(get("/api/v1/assignments/forms").param("paged", "false")
                    .param("referenceVersion", referenceVersion))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paged").value(false))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.size").value(0))
                .andExpect(jsonPath("$.assignments").isArray())
                .andExpect(jsonPath("$.assignments").isEmpty());
        }

        verifyNoInteractions(assignments);
    }

    /** A paged read gets the empty page it asked for, as a scope with nothing in it gets from the database. */
    @Test
    void anEmptyScopesPagedReadAnswersThePageItAskedFor() throws Exception {
        signedInWithTeams(Set.of());

        mvc.perform(get("/api/v1/assignments/forms").param("page", "2").param("size", "50"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.paged").value(true))
            .andExpect(jsonPath("$.page").value(2))
            .andExpect(jsonPath("$.size").value(50))
            .andExpect(jsonPath("$.totalPages").value(0))
            .andExpect(jsonPath("$.totalElements").value(0))
            .andExpect(jsonPath("$.nextPage").doesNotExist())
            .andExpect(jsonPath("$.assignments").isEmpty());

        verifyNoInteractions(assignments);
    }

    @Test
    void anEmptyScopeListsNoAssignmentsWithoutAQuery() throws Exception {
        signedInWithTeams(Set.of());

        mvc.perform(get("/api/v1/assignments").param("paged", "false"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.paged").value(false))
            .andExpect(jsonPath("$.assignments").isEmpty());

        verifyNoInteractions(assignments);
    }

    @Test
    void aUserWithATeamGetsTheServicesAnswer() throws Exception {
        signedInWithTeams(Set.of("team0000001"));
        AssignmentWithAccessDto assignment = new AssignmentWithAccessDto();
        assignment.setId("asgn0000001");
        when(assignments.getAllUserAccessibleDto(any(), any(), eq(2)))
            .thenReturn(new PageImpl<>(List.of(assignment)));

        mvc.perform(get("/api/v1/assignments/forms").param("paged", "false").param("referenceVersion", "2"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.assignments[0].id").value("asgn0000001"));

        verify(assignments).getAllUserAccessibleDto(any(), any(), eq(2));
    }

    private static void signedInWithTeams(Set<String> teams) {
        CurrentUserDetails user = mock(CurrentUserDetails.class);
        when(user.isSuper()).thenReturn(false);
        when(user.getUserTeamsUIDs()).thenReturn(teams);
        SecurityContextHolder.getContext().setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
    }
}
