package org.nmcpye.datarun.jpa.accessfilter;

import org.nmcpye.datarun.datatemplateelement.FormDataElementConf;
import org.nmcpye.datarun.jpa.datatemplate.TemplateVersion;
import org.nmcpye.datarun.jpa.datatemplate.repository.TemplateVersionRepository;
import org.nmcpye.datarun.jpa.option.OptionSet;
import org.nmcpye.datarun.security.CurrentUserDetails;
import org.nmcpye.datarun.security.SecurityUtils;
import org.nmcpye.datarun.apiquery.QueryRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * @author Hamza Assada
 * @since 21/03/2025
 */
@Component
public class OptionSetFilter extends DefaultJpaFilter<OptionSet> {
    private final TemplateVersionRepository templateRepository;

    public OptionSetFilter(TemplateVersionRepository templateRepository) {
        this.templateRepository = templateRepository;
    }

    /**
     * The sets the user's forms name, an administrator's every set; a deleted set only when the request asks for
     * deleted ones ({@code includeDeleted}).
     */
    @Override
    public Specification<OptionSet> getAccessSpecification(CurrentUserDetails user,
                                                           QueryRequest queryRequest) {
        Set<String> userOptionSets = getUserOptionSets();

        Specification<OptionSet> spec = (root, query, cb) -> {
            if (user.isSuper()) {
                return cb.conjunction();
            } else {
                return root.get("uid").in(userOptionSets);
            }
        };

        if (queryRequest == null || !queryRequest.isIncludeDeleted()) {
            spec = spec.and((root, query, cb) -> cb.isNull(root.get("deletedAt")));
        }
        return spec;
    }

    private Set<String> getUserOptionSets() {
        return getUserFormsWithWritePermission()
            .stream().flatMap(f -> f.getFields().stream())
            .filter(f -> f.getType().isOptionsType())
            .map(FormDataElementConf::getOptionSet)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    }

    public Collection<TemplateVersion> getUserFormsWithWritePermission() {
        final var currentUser = SecurityUtils.getCurrentUserDetailsOrThrow();
        List<TemplateVersion> versions = templateRepository
            .findDistinctByTemplateUidInOrderByVersionNumberDesc(currentUser.getUserFormsUIDs());
        return versions;
    }
}
