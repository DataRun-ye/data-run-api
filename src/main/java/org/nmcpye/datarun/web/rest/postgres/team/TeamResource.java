package org.nmcpye.datarun.web.rest.postgres.team;

import jakarta.validation.constraints.NotNull;
import org.nmcpye.datarun.jpa.team.Team;
import org.nmcpye.datarun.jpa.team.repository.TeamRepository;
import org.nmcpye.datarun.jpa.team.service.TeamService;
import org.nmcpye.datarun.security.AuthoritiesConstants;
import org.nmcpye.datarun.web.rest.common.ApiVersion;
import org.nmcpye.datarun.web.rest.common.PagedResponse;
import org.nmcpye.datarun.web.rest.errors.BadRequestAlertException;
import org.nmcpye.datarun.apiquery.QueryRequest;
import org.nmcpye.datarun.web.rest.postgres.JpaBaseResource;
import org.nmcpye.datarun.web.rest.v1.paging.PagingConfigurator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import tech.jhipster.web.util.HeaderUtil;
import tech.jhipster.web.util.ResponseUtil;

import java.net.URISyntaxException;
import java.util.Objects;
import java.util.Optional;


/**
 * REST controller for managing {@link Team}.
 */
@RestController
@RequestMapping(value = {TeamResource.CUSTOM, TeamResource.V1})
@PreAuthorize("hasAnyAuthority(\"" + AuthoritiesConstants.ADMIN + "\", \"" + AuthoritiesConstants.USER + "\")")
public class TeamResource extends JpaBaseResource<Team> {
    protected static final String NAME = "/teams";
    protected static final String CUSTOM = ApiVersion.API_CUSTOM + NAME;
    protected static final String V1 = ApiVersion.API_V1 + NAME;

    private final Logger log = LoggerFactory.getLogger(TeamResource.class);

    private final TeamService teamService;

    private final TeamRepository teamRepository;

    public TeamResource(TeamService teamService,
                        TeamRepository teamRepository) {
        super(teamService, teamRepository);
        this.teamService = teamService;
        this.teamRepository = teamRepository;
    }

    @Override
    protected String getName() {
        return "teams";
    }

    /**
     * The single read, {@code GET /{id}} on both mappings, finds a team only in the user's scope: an admin any team,
     * anyone else one of their teams or a team one of them manages ({@link TeamService#findReadableByIdOrUid}). Any
     * other id answers 404, as an unknown one does, so the answer never tells that a team exists or who is in it. The
     * inherited read found any team, its members' contact details included; no client called it between 2026-12-01
     * and 2026-12-18 (production's route-use record). The list, {@code byLastModified} and the query route were scoped
     * to the user's own teams already.
     */
    @Override
    protected Optional<Team> findForRead(String id) {
        return teamService.findReadableByIdOrUid(id);
    }

    @GetMapping("managed")
    protected ResponseEntity<PagedResponse<?>> getAllManaged(
        QueryRequest queryRequest) {
        Pageable pageable = queryRequest.getPageable();

        Page<Team> processedPage = teamService.findAllManagedByUser(pageable, queryRequest);

        String next = PagingConfigurator.createNextPageLink(processedPage);

        PagedResponse<Team> response = PagingConfigurator.initPageResponse(processedPage, next, getName());
        return ResponseEntity.ok(response);
    }

    /**
     * {@code PATCH  /teams/:id} : Partial updates given fields of an existing team, field will ignore if it is null
     *
     * @param uid  the id of the team to save.
     * @param team the team to update.
     * @return the {@link ResponseEntity} with status {@code 200 (OK)} and with body the updated team,
     * or with status {@code 400 (Bad Request)} if the team is not valid,
     * or with status {@code 404 (Not Found)} if the team is not found,
     * or with status {@code 500 (Internal Server Error)} if the team couldn't be updated.
     * @throws URISyntaxException if the Location URI syntax is incorrect.
     */
    // Replaces a team's members and settings: admins only. The class allows
    // field users, who must not add themselves to a team or disable one.
    @PreAuthorize("hasAuthority(\"" + AuthoritiesConstants.ADMIN + "\")")
    @PatchMapping(value = "/teams/{uid}", consumes = {"application/json", "application/merge-patch+json"})
    public ResponseEntity<Team> partialUpdateTeam(
        @PathVariable(value = "uid", required = false) final String uid,
        @NotNull @RequestBody Team team
    ) throws URISyntaxException {
        log.debug("REST request to partial update Team partially : {}, {}", uid, team);
        if (team.getUid() == null) {
            throw new BadRequestAlertException("Invalid uid", getName(), "idnull");
        }

        if (!Objects.equals(uid, team.getUid())) {
            throw new BadRequestAlertException("Invalid ID", getName(), "idinvalid");
        }

        if (!teamService.existsByUid(uid)) {
            throw new BadRequestAlertException("Entity not found", getName(), "idnotfound");
        }

        Optional<Team> result = teamService.partialUpdate(team);

        return ResponseUtil.wrapOrNotFound(
            result,
            HeaderUtil.createEntityUpdateAlert(applicationName, true, getName(), team.getUid())
        );
    }

    // Rewrites the form permissions of every team: admins only. The class
    // allows field users, who must not trigger a table-wide rewrite.
    @PreAuthorize("hasAuthority(\"" + AuthoritiesConstants.ADMIN + "\")")
    @GetMapping("/migrate")
    public ResponseEntity<String> updatePaths() throws Exception {
        log.info("REST request to migrate team form permissions");
        teamService.runFormPermissionsMigration();

        return ResponseEntity.ok("Paths updated successfully");
    }
}
