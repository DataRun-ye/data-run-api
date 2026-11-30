package org.nmcpye.datarun.jpa.assignment.service;

import org.nmcpye.datarun.jpa.assignment.Assignment;
import org.nmcpye.datarun.jpa.assignment.dto.AssignmentWithAccessDto;
import org.nmcpye.datarun.jpa.common.JpaIdentifiableObjectService;
import org.nmcpye.datarun.apiquery.QueryRequest;
import org.springframework.data.domain.Page;

import java.util.Optional;

public interface AssignmentService
    extends JpaIdentifiableObjectService<Assignment> {

    Page<AssignmentWithAccessDto> getAllUserAccessibleDto(
        QueryRequest queryRequest,
        String jsonQueryBody,
        int referenceVersion);

    Optional<Assignment> findAccessibleByIdOrUid(String idOrUid);
}
