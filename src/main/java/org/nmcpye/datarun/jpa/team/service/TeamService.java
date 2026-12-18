package org.nmcpye.datarun.jpa.team.service;

import org.nmcpye.datarun.jpa.common.JpaIdentifiableObjectService;
import org.nmcpye.datarun.jpa.team.Team;
import org.nmcpye.datarun.apiquery.QueryRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;

/**
 * Service Interface for managing {@link Team}.
 */
public interface TeamService
    extends JpaIdentifiableObjectService<Team> {

    Page<Team> findAllManagedByUser(Pageable pageable, QueryRequest queryRequest);

    /**
     * The team with this id or uid, only if the current user may read it
     * ({@link org.nmcpye.datarun.jpa.team.repository.TeamSpecifications#currentUserMayRead}); empty otherwise, as for
     * an unknown team.
     */
    Optional<Team> findReadableByIdOrUid(String id);

    Optional<Team> partialUpdate(Team team);

    void runFormPermissionsMigration();
}
