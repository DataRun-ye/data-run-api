package org.nmcpye.datarun.web.rest.postgres.optionset;

import org.nmcpye.datarun.jpa.option.OptionSet;
import org.nmcpye.datarun.jpa.option.repository.OptionSetRepository;
import org.nmcpye.datarun.jpa.option.service.OptionSetService;
import org.nmcpye.datarun.security.AuthoritiesConstants;
import org.nmcpye.datarun.web.rest.common.ApiVersion;
import org.nmcpye.datarun.web.rest.postgres.JpaBaseResource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.nmcpye.datarun.web.rest.postgres.optionset.OptionSetResource.CUSTOM;
import static org.nmcpye.datarun.web.rest.postgres.optionset.OptionSetResource.V1;

/**
 * REST controller for managing {@link OptionSet}.
 */
@RestController
@RequestMapping(value = {CUSTOM, V1})
@PreAuthorize("hasAnyAuthority(\"" + AuthoritiesConstants.ADMIN + "\", \"" + AuthoritiesConstants.USER + "\")")
public class OptionSetResource
    extends JpaBaseResource<OptionSet> {

    protected static final String NAME = "/optionSets";
    protected static final String CUSTOM = ApiVersion.API_CUSTOM + NAME;
    protected static final String V1 = ApiVersion.API_V1 + NAME;
    private final OptionSetRepository optionSetRepository;

    public OptionSetResource(OptionSetService optionSetService,
                             OptionSetRepository optionSetRepository) {
        super(optionSetService, optionSetRepository);
        this.optionSetRepository = optionSetRepository;
    }

    @Override
    protected String getName() {
        return "optionSets";
    }
}
