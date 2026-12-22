package org.nmcpye.datarun.web.rest.postgres.assignment;

import org.nmcpye.datarun.common.exceptions.DatabaseFailures;
import org.nmcpye.datarun.common.exceptions.IllegalQueryException;
import org.nmcpye.datarun.common.feedback.ErrorCode;
import org.nmcpye.datarun.common.feedback.ErrorMessage;
import org.nmcpye.datarun.jpa.assignment.Assignment;
import org.nmcpye.datarun.jpa.assignment.dto.AssignmentWithAccessDto;
import org.nmcpye.datarun.jpa.assignment.repository.AssignmentRepository;
import org.nmcpye.datarun.jpa.assignment.service.AssignmentService;
import org.nmcpye.datarun.security.AuthoritiesConstants;
import org.nmcpye.datarun.security.CurrentUserDetails;
import org.nmcpye.datarun.web.rest.common.ApiVersion;
import org.nmcpye.datarun.web.rest.common.PagedResponse;
import org.nmcpye.datarun.apiquery.QueryRequest;
import org.nmcpye.datarun.web.rest.postgres.JpaBaseResource;
import org.nmcpye.datarun.web.rest.v1.paging.PagingConfigurator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * REST Extended controller for managing {@link Assignment}.
 */
@RestController
@RequestMapping(value = {AssignmentResource.CUSTOM, AssignmentResource.V1})
@PreAuthorize("hasAnyAuthority(\"" + AuthoritiesConstants.ADMIN + "\", \"" + AuthoritiesConstants.USER + "\")")
public class AssignmentResource
    extends JpaBaseResource<Assignment> {
    protected static final String NAME = "/assignments";
    protected static final String CUSTOM = ApiVersion.API_CUSTOM + NAME;
    protected static final String V1 = ApiVersion.API_V1 + NAME;

    /**
     * The assignment table's unique rules, by constraint name, with what each allows one assignment for. Changesets
     * 1750724452446-39 and -40 name the first two; PostgreSQL named the code's when add-name-to-assignment added the
     * column. Production's schema has the same three names.
     */
    private static final Map<String, String> UNIQUE_RULES = Map.of(
        "uc_assignment_activity_id", "activity, org unit and team",
        "assignment_code_key", "code",
        "uc_assignment_uid", "uid");

    private final Logger log = LoggerFactory.getLogger(AssignmentResource.class);

    private final AssignmentService assignmentService;

    public AssignmentResource(AssignmentService assignmentService,
                              AssignmentRepository assignmentRepository) {
        super(assignmentService, assignmentRepository);
        this.assignmentService = assignmentService;
    }

    /**
     * The user's assignments with the forms each grants them, read by the phone's sync. A user whose scope is empty,
     * as when their only activity is disabled, gets 200 and an empty list ({@link #findInScope}), as on every other
     * list read; through 6.5.12 this route answered them 403, which app 6.1.3 shows as a sync not completed.
     */
    @RequestMapping(value = "forms", method = {RequestMethod.GET, RequestMethod.POST})
    protected ResponseEntity<PagedResponse<?>> getAllDto(QueryRequest queryRequest,
                                                         @RequestBody(required = false) String jsonQuery,
                                                         @RequestParam(name = "referenceVersion", required = false, defaultValue = "0")
                                                         int referenceVersion,
                                                         @AuthenticationPrincipal CurrentUserDetails user) throws Exception {
        log.debug("REST request to getAll {}:{}", user.getUsername(), getName());

        Page<AssignmentWithAccessDto> processedPage = findInScope(user, queryRequest,
            () -> assignmentService.getAllUserAccessibleDto(queryRequest, jsonQuery, referenceVersion));

        String next = PagingConfigurator.createNextPageLink(processedPage);

        PagedResponse<AssignmentWithAccessDto> response = PagingConfigurator.initPageResponse(processedPage, next, getName());
        return ResponseEntity.ok(response);
    }

    /**
     * A save that breaks one of the assignment table's unique rules is refused, naming the rule (E1125, 400), on every
     * route that saves an assignment: {@code PUT /{uid}}, {@code POST}, {@code POST /bulk} and {@code POST /return}.
     * The database refuses it at the save's commit, and nothing of it is stored; through 6.5.11 it answered 500. Any
     * other database failure answers as before.
     */
    @Override
    protected RuntimeException saveFailure(DataIntegrityViolationException failure, Assignment assignment) {
        return DatabaseFailures.constraint(failure)
            .filter(UNIQUE_RULES::containsKey)
            .<RuntimeException>map(rule -> new IllegalQueryException(
                new ErrorMessage(ErrorCode.E1125, assignment.getUid(), rule, UNIQUE_RULES.get(rule))))
            .orElse(failure);
    }

    @Override
    protected String getName() {
        return "assignments";
    }
}
