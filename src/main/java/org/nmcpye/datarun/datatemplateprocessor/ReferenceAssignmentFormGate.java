package org.nmcpye.datarun.datatemplateprocessor;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.nmcpye.datarun.jpa.assignment.Assignment;
import org.nmcpye.datarun.jpa.assignment.dto.AssignmentFormDto;
import org.nmcpye.datarun.jpa.assignment.dto.AssignmentWithAccessDto;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(ReferenceFormProperties.class)
public class ReferenceAssignmentFormGate {

    private final ReferenceTemplateCapabilityService capabilityService;
    private final ReferenceFormProperties properties;

    @PostConstruct
    void logTheMinimum() {
        log.info("Reference forms go to apps asking with referenceVersion {} or more",
            properties.getMinReferenceVersion());
    }

    /**
     * Takes the Reference forms out of each response's accessible forms for an app that asks below the configured
     * minimum ({@link ReferenceFormProperties#getMinReferenceVersion()}, 1 unless set): one that cannot open them, or,
     * once the minimum is raised, one that may no longer receive them. A response that loses a form gets a filtered
     * copy of its own, in the order its set had: the set it carries came from {@code AssignmentFormAccessService},
     * which may hand out an immutable one (the empty set of an assignment without forms), and is not the gate's to
     * change.
     */
    public void filterUnsupportedForms(
        Collection<Assignment> assignments,
        Collection<AssignmentWithAccessDto> responses,
        int referenceVersion) {
        if (referenceVersion >= properties.getMinReferenceVersion() || assignments == null || assignments.isEmpty()) {
            return;
        }

        Set<String> assignedFormUids = assignments.stream()
            .filter(Objects::nonNull)
            .flatMap(assignment -> Optional.ofNullable(assignment.getForms())
                .orElse(Set.of())
                .stream())
            .collect(HashSet::new, Set::add, Set::addAll);

        Set<String> unsupportedFormUids =
            capabilityService.findReferenceTemplateUids(assignedFormUids);
        if (unsupportedFormUids.isEmpty() || responses == null) {
            return;
        }

        for (AssignmentWithAccessDto response : responses) {
            Set<AssignmentFormDto> forms = response == null ? null : response.getAccessibleForms();
            if (forms != null && forms.stream().anyMatch(form -> unsupportedFormUids.contains(form.getForm()))) {
                response.setAccessibleForms(forms.stream()
                    .filter(form -> !unsupportedFormUids.contains(form.getForm()))
                    .collect(Collectors.toCollection(LinkedHashSet::new)));
            }
        }
    }
}
