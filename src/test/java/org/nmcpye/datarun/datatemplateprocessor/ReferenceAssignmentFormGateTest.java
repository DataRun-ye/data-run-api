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
        gate = gate(new ReferenceFormProperties());
    }

    private ReferenceAssignmentFormGate gate(ReferenceFormProperties properties) {
        return new ReferenceAssignmentFormGate(capabilityService, properties);
    }

    private static ReferenceFormProperties minimum(int minReferenceVersion) {
        ReferenceFormProperties properties = new ReferenceFormProperties();
        properties.setMinReferenceVersion(minReferenceVersion);
        return properties;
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

    /** At the default minimum, 1, an app 6.1.2 request keeps its Reference forms, as before the setting. */
    @Test
    void atTheDefaultMinimumReferenceVersionOneLeavesAccessibleFormsUnchanged() {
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

    /**
     * At go-live the minimum is raised to 2: app 6.1.2, which asks with {@code referenceVersion=1}
     * (m@v6.1.2 lib/datasource/remote_data_sources/assignment_datasource.dart:66-67), no longer receives the Reference
     * forms, and its other forms stay.
     */
    @Test
    void atMinimumTwoAnApp612RequestLosesTheReferenceFormsOnly() {
        Assignment assignment = new Assignment();
        assignment.setForms(Set.of("ordinary01", "reference01"));
        AssignmentWithAccessDto response = new AssignmentWithAccessDto();
        response.setAccessibleForms(new HashSet<>(Set.of(form("ordinary01"), form("reference01"))));
        when(capabilityService.findReferenceTemplateUids(Set.of("ordinary01", "reference01")))
            .thenReturn(Set.of("reference01"));

        gate(minimum(2)).filterUnsupportedForms(List.of(assignment), List.of(response), 1);

        assertEquals(
            Set.of("ordinary01"),
            response.getAccessibleForms().stream()
                .map(AssignmentFormDto::getForm)
                .collect(java.util.stream.Collectors.toSet()));
    }

    /**
     * App 6.1.3 asks with {@code referenceVersion=2}
     * (m@release/6.1.3 lib/datasource/remote_data_sources/assignment_datasource.dart:54-57): at minimum 2 it keeps
     * every form, as at 1.
     */
    @Test
    void atMinimumTwoAnApp613RequestKeepsEveryForm() {
        for (int minimum : new int[]{1, 2}) {
            Assignment assignment = new Assignment();
            assignment.setForms(Set.of("ordinary01", "reference01"));
            AssignmentWithAccessDto response = new AssignmentWithAccessDto();
            response.setAccessibleForms(new HashSet<>(Set.of(form("ordinary01"), form("reference01"))));

            gate(minimum(minimum)).filterUnsupportedForms(List.of(assignment), List.of(response), 2);

            assertEquals(2, response.getAccessibleForms().size(), "minimum " + minimum);
        }
        verifyNoInteractions(capabilityService);
    }

    private AssignmentFormDto form(String uid) {
        return AssignmentFormDto.builder().form(uid).build();
    }
}
