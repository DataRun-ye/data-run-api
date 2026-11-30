package org.nmcpye.datarun.datatemplateprocessor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.jpa.assignment.Assignment;
import org.nmcpye.datarun.jpa.assignment.dto.AssignmentFormDto;
import org.nmcpye.datarun.jpa.assignment.dto.AssignmentWithAccessDto;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReferenceAssignmentFormGateTest {

    private ReferenceTemplateCapabilityService capabilityService;
    private ReferenceAssignmentFormGate gate;

    @BeforeEach
    void setUp() {
        capabilityService = mock(ReferenceTemplateCapabilityService.class);
        gate = new ReferenceAssignmentFormGate(capabilityService);
    }

    @Test
    void oldClientKeepsOrdinaryFormAndExcludesReferenceForm() {
        Assignment assignment = new Assignment();
        assignment.setForms(Set.of("ordinary01", "reference01"));

        AssignmentWithAccessDto response = new AssignmentWithAccessDto();
        response.setAccessibleForms(new HashSet<>(Set.of(
            form("ordinary01"),
            form("reference01"))));

        when(capabilityService.findReferenceTemplateUids(
            Set.of("ordinary01", "reference01")))
            .thenReturn(Set.of("reference01"));

        gate.filterUnsupportedForms(
            List.of(assignment),
            List.of(response),
            0);

        assertEquals(
            Set.of("ordinary01"),
            response.getAccessibleForms().stream()
                .map(AssignmentFormDto::getForm)
                .collect(java.util.stream.Collectors.toSet()));
        verify(capabilityService).findReferenceTemplateUids(
            Set.of("ordinary01", "reference01"));
    }

    /**
     * The sets a response carries are not the gate's: here both are immutable, as the empty set of an assignment
     * without forms is. The one that loses a Reference form gets a copy of its own; the other is left as it was.
     */
    @Test
    void oldClientGetsFilteredCopiesAndNoSetItWasGivenIsChanged() {
        Assignment withReference = new Assignment();
        withReference.setForms(Set.of("ordinary01", "reference01"));
        Assignment withoutForms = new Assignment();
        withoutForms.setForms(null);

        Set<AssignmentFormDto> given = Set.of(form("ordinary01"), form("reference01"));
        AssignmentWithAccessDto referenceResponse = new AssignmentWithAccessDto();
        referenceResponse.setAccessibleForms(given);
        AssignmentWithAccessDto emptyResponse = new AssignmentWithAccessDto();
        Set<AssignmentFormDto> none = Set.of();
        emptyResponse.setAccessibleForms(none);

        when(capabilityService.findReferenceTemplateUids(Set.of("ordinary01", "reference01")))
            .thenReturn(Set.of("reference01"));

        gate.filterUnsupportedForms(
            List.of(withReference, withoutForms),
            List.of(referenceResponse, emptyResponse),
            0);

        assertEquals(
            Set.of("ordinary01"),
            referenceResponse.getAccessibleForms().stream()
                .map(AssignmentFormDto::getForm)
                .collect(java.util.stream.Collectors.toSet()));
        assertEquals(2, given.size(), "the set it was given");
        assertSame(none, emptyResponse.getAccessibleForms());
    }

    @Test
    void referenceVersionOneLeavesAccessibleFormsUnchanged() {
        Assignment assignment = new Assignment();
        assignment.setForms(Set.of("reference01"));

        AssignmentWithAccessDto response = new AssignmentWithAccessDto();
        response.setAccessibleForms(new HashSet<>(Set.of(
            form("reference01"))));

        gate.filterUnsupportedForms(
            List.of(assignment),
            List.of(response),
            1);

        assertEquals(1, response.getAccessibleForms().size());
        verifyNoInteractions(capabilityService);
    }

    private AssignmentFormDto form(String uid) {
        return AssignmentFormDto.builder().form(uid).build();
    }
}
