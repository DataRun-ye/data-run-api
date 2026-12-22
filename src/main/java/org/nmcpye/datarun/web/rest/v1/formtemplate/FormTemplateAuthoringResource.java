package org.nmcpye.datarun.web.rest.v1.formtemplate;

import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.nmcpye.datarun.common.EntitySaveSummaryVM;
import org.nmcpye.datarun.common.exceptions.IllegalQueryException;
import org.nmcpye.datarun.jpa.datatemplate.dto.DataTemplateInstanceDto;
import org.nmcpye.datarun.jpa.datatemplate.service.DataTemplateInstanceService;
import org.nmcpye.datarun.security.AuthoritiesConstants;
import org.nmcpye.datarun.security.CurrentUserDetails;
import org.nmcpye.datarun.security.SecurityUtils;
import org.nmcpye.datarun.security.authorization.ResourceApiAuthorization;
import org.nmcpye.datarun.web.rest.common.ApiVersion;
import org.nmcpye.datarun.web.rest.common.PagedResponse;
import org.nmcpye.datarun.datatemplateprocessor.FormTemplateProcessor;
import org.nmcpye.datarun.apiquery.QueryRequest;
import org.nmcpye.datarun.web.rest.v1.paging.PagingConfigurator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tech.jhipster.web.util.HeaderUtil;
import tech.jhipster.web.util.ResponseUtil;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static org.nmcpye.datarun.web.rest.v1.formtemplate.FormTemplateAuthoringResource.V1;

@RestController
@RequestMapping(value = {V1})
@PreAuthorize("hasAnyAuthority(\"" + AuthoritiesConstants.ADMIN + "\", \"" + AuthoritiesConstants.USER + "\")")
@Slf4j
public class FormTemplateAuthoringResource {
    protected static final String NAME = "/dataFormTemplates";
    protected static final String V1 = ApiVersion.API_V1 + NAME;

    private final FormTemplateProcessor formTemplateProcessor;
    private final DataTemplateInstanceService templateService;
    private final ResourceApiAuthorization resourceApiAuthorization;

    @Value("${jhipster.clientApp.name}")
    protected String applicationName;

    public FormTemplateAuthoringResource(
        FormTemplateProcessor formTemplateProcessor,
        DataTemplateInstanceService templateService,
        ResourceApiAuthorization resourceApiAuthorization
    ) {
        this.formTemplateProcessor = formTemplateProcessor;
        this.templateService = templateService;
        this.resourceApiAuthorization = resourceApiAuthorization;
    }


    protected String getName() {
        return "dataFormTemplates";
    }

    /**
     * {@code GET  /Ts} : get all the entities.
     *
     * @param queryRequest the query request parameters.
     * @return the {@link ResponseEntity} with status {@code 200 (OK)} and the list of assignments in body.
     */
    @GetMapping(value = "")
    protected ResponseEntity<PagedResponse<?>> getAll(QueryRequest queryRequest,
                                                      @RequestBody(required = false) String jsonQueryBody) throws Exception {
        final var userLogin = SecurityUtils.getCurrentUserLoginOrThrow();
        log.debug("REST request to getAll {}:{}", userLogin, getName());

        Page<DataTemplateInstanceDto> processedPage = getList(queryRequest, jsonQueryBody);

        String next = PagingConfigurator.createNextPageLink(processedPage);

        PagedResponse<DataTemplateInstanceDto> response = PagingConfigurator.initPageResponse(processedPage, next, getName());
        return ResponseEntity.ok(response);
    }

    protected Page<DataTemplateInstanceDto> getList(QueryRequest queryRequest, String jsonQueryBody) {
        final var user = SecurityUtils.getCurrentUserDetailsOrThrow();
        requireScope(user);
        return templateService.findAllByUser(queryRequest, jsonQueryBody);
    }

    @PreAuthorize("hasAnyAuthority(\"" + AuthoritiesConstants.ADMIN + "\")")
    @PostMapping("/bulk")
    public ResponseEntity<EntitySaveSummaryVM> saveAll(@Valid @RequestBody List<DataTemplateInstanceDto> entities) {
        log.debug("REST request to saveAll all {}", getName());
        EntitySaveSummaryVM summary = new EntitySaveSummaryVM();
        for (DataTemplateInstanceDto entity : entities) {
            saveEntity(entity, summary);
        }
        return ResponseEntity.ok(summary);
    }

    @PreAuthorize("hasAnyAuthority(\"" + AuthoritiesConstants.ADMIN + "\")")
    @PostMapping
    public ResponseEntity<EntitySaveSummaryVM> saveOne(@Valid @RequestBody DataTemplateInstanceDto formTemplate) {
        log.debug("REST request to saveOne {}", getName());
        EntitySaveSummaryVM summary = new EntitySaveSummaryVM();
//        final var validated = formTemplateProcessor.validate(formTemplate);

        this.saveEntity(formTemplate, summary);

        return ResponseEntity.ok(summary);
    }

    @PreAuthorize("hasAnyAuthority(\"" + AuthoritiesConstants.ADMIN + "\")")
    @PostMapping("/return")
    public ResponseEntity<?> saveReturnSaved(@Valid @RequestBody DataTemplateInstanceDto entity) {
        log.info("Request to save and return {}:{}", entity.getClass().getSimpleName(), entity.getUid());
        EntitySaveSummaryVM summary = new EntitySaveSummaryVM();
        final var saved = saveEntity(entity, summary);

        return ResponseEntity.ok(Objects.requireNonNullElse(saved, summary));
    }

    protected DataTemplateInstanceDto saveEntity(DataTemplateInstanceDto payLoadEntity, EntitySaveSummaryVM summary) {
        var processedEntity = preProcess(payLoadEntity);
        try {
            boolean existingTemplate = processedEntity.getUid() != null
                && templateService.existsByUid(processedEntity.getUid());
            processedEntity = templateService.publishVersion(processedEntity);
            if (existingTemplate) {
                summary.getUpdated().add(processedEntity.getUid());
            } else {
                summary.getCreated().add(processedEntity.getUid());
            }
        } catch (Exception e) {
            log.error("REST Error Saving payLoadEntity {}:{}", "FormTemplate", payLoadEntity.getUid());
            summary.getFailed().put(payLoadEntity.getUid(), e.getMessage());
            throw new IllegalQueryException(e.getMessage());
        }
        return processedEntity;
    }

    @PreAuthorize("hasAnyAuthority(\"" + AuthoritiesConstants.ADMIN + "\")")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteByIdUid(@PathVariable("id") String id) {
        log.debug("REST request to delete from {}: {}", getName(), id);
        templateService.deleteByUid(id);
        return ResponseEntity
            .noContent()
            .headers(HeaderUtil
                .createEntityDeletionAlert(applicationName, true, getName(), id)).build();
    }

    /**
     * The single read follows the list's access rule ({@link DataTemplateInstanceService#findReadableByUid}): a
     * template outside the user's list answers 404, as an unknown one does. An administrator reads any.
     */
    @GetMapping("/{id}")
    public ResponseEntity<DataTemplateInstanceDto> getById(@PathVariable("id") String id) {
        final var user = SecurityUtils.getCurrentUserDetailsOrThrow();
        requireScope(user);
        log.debug("REST request to get from {}: {}", getName(), id);
        Optional<DataTemplateInstanceDto> entity = templateService.findReadableByUid(id);
        return ResponseUtil.wrapOrNotFound(entity);
    }

    /**
     * Refuses (403) a user whose scope is empty ({@link ResourceApiAuthorization#hasScope}): the authoring list and
     * single read call it.
     */
    protected void requireScope(CurrentUserDetails currentUser) throws ResponseStatusException {
        if (!resourceApiAuthorization.hasScope(currentUser)) {
            log.warn("REST Prevent Access, no resource API access `{}`:`{}`", getName(), currentUser);
            throw new AccessDeniedException("You Hava No Business Here");
        }
    }

    protected DataTemplateInstanceDto preProcess(DataTemplateInstanceDto entity) {
        return (DataTemplateInstanceDto) formTemplateProcessor
            .processMetadata(formTemplateProcessor.validate(entity));
    }
}
