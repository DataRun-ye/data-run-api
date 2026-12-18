package org.nmcpye.datarun.web.rest.common;

import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.nmcpye.datarun.common.*;
import org.nmcpye.datarun.common.repository.CreateAccessDeniedException;
import org.nmcpye.datarun.common.repository.DeleteAccessDeniedException;
import org.nmcpye.datarun.common.repository.UpdateAccessDeniedException;
import org.nmcpye.datarun.security.CurrentUserDetails;
import org.nmcpye.datarun.security.SecurityUtils;
import org.nmcpye.datarun.web.rest.errors.BadRequestAlertException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tech.jhipster.web.util.HeaderUtil;

import java.io.Serializable;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;

@Slf4j
public abstract class BaseReadWriteResource<T extends IdentifiableObject<ID>, ID extends Serializable>
    extends BaseReadResource<T, ID> {

    @Value("${jhipster.clientApp.name}")
    protected String applicationName;

    protected BaseReadWriteResource(IdentifiableObjectService<T, ID> identifiableObjectService,
                                    IdentifiableObjectRepository<T, ID> repository) {
        super(identifiableObjectService, repository);
    }

    @PostMapping("/bulk")
    public ResponseEntity<EntitySaveSummaryVM> saveAll(@RequestBody List<@Valid T> entities) {
        log.debug("REST request to saveAll all {}", getName());
        EntitySaveSummaryVM summary = new EntitySaveSummaryVM();
        for (T entity : entities) {
            saveEntity(entity, summary);
        }
        return ResponseEntity.ok(summary);
    }

    @PostMapping
    public ResponseEntity<EntitySaveSummaryVM> saveOne(@Valid @RequestBody T payLoadEntity) {
        EntitySaveSummaryVM summary = new EntitySaveSummaryVM();
        saveEntity(payLoadEntity, summary);
        return ResponseEntity.ok(summary);
    }

    @PostMapping("/return")
    public ResponseEntity<?> saveReturnSaved(@Valid @RequestBody T payLoadEntity) {
        log.info("Request to save and return {}:{}", payLoadEntity.getClass().getSimpleName(), payLoadEntity.getUid());
        EntitySaveSummaryVM summary = new EntitySaveSummaryVM();
        saveEntity(payLoadEntity, summary);
        if (payLoadEntity.getUid() != null) {
            return ResponseEntity.ok(payLoadEntity);
        }
        return ResponseEntity.ok(summary);
    }

//    protected T preProcess(List<T> payLoadEntity) {
        protected List<T> preProcess(List<T> payLoadEntity) {
        // do nothing
        return payLoadEntity;
    }

    protected void saveEntity(T payLoadEntity, EntitySaveSummaryVM summary) {
        final var user = SecurityUtils.getCurrentUserDetailsOrThrow();
        requireResourceApiAccess(user);
        var processedEntity = preProcess(List.of(payLoadEntity)).stream().findFirst().get();
        if (identifiableObjectService.findByIdOrUid(processedEntity).isPresent()) {
            if (resourceApiAuthorization.canManage(user)) {
                processedEntity = write(identifiableObjectService::update, processedEntity);
                summary.getUpdated().add(processedEntity.getUid());
            } else {
                throw new CreateAccessDeniedException("You have no right to send things here");
            }
        } else {
            if (resourceApiAuthorization.canManage(user)) {
                processedEntity = write(identifiableObjectService::save, processedEntity);
                summary.getCreated().add(processedEntity.getUid());
            } else {
                throw new UpdateAccessDeniedException("You have no right to send things here");
            }
        }
    }

    /** One save of the entity, new or existing, answered by {@link #saveFailure} when the database refuses it. */
    private T write(UnaryOperator<T> save, T entity) {
        try {
            return save.apply(entity);
        } catch (DataIntegrityViolationException failure) {
            throw saveFailure(failure, entity);
        }
    }

    /**
     * What a save answers when the database refuses it, a constraint of the entity's table for one: here the failure
     * as it is, which answers 500. A resource whose table has rules an admin's save can break overrides it to answer
     * them as refusals.
     */
    protected RuntimeException saveFailure(DataIntegrityViolationException failure, T entity) {
        return failure;
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN')")
    public ResponseEntity<Void> deleteByIdUid(@PathVariable("id") String id,
                                              @AuthenticationPrincipal CurrentUserDetails user) {
        requireResourceApiAccess(user);
        log.debug("REST request to delete from {}: {}", getName(), id);
        final var entity = identifiableObjectService.findByUid(id).orElseThrow();
        if (resourceApiAuthorization.canManage(user)) {
            identifiableObjectService.delete(entity);
        } else {
            throw new DeleteAccessDeniedException("");
        }

        return ResponseEntity
            .noContent()
            .headers(HeaderUtil
                .createEntityDeletionAlert(applicationName, true, getName(), id)).build();
    }

    @PutMapping("/{uid}")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN')")
    public ResponseEntity<T> updateEntity(
        @PathVariable(value = "uid", required = false) final String uid,
        @Valid @RequestBody T entity, @AuthenticationPrincipal CurrentUserDetails user
    ) throws URISyntaxException {
        requireResourceApiAccess(user);
        log.debug("REST request to delete from {}: {}", getName(), uid);
        if (entity.getUid() == null) {
            throw new BadRequestAlertException("Invalid uid", getName(), "uid is null");
        }

        if (!Objects.equals(uid, entity.getUid())) {
            throw new BadRequestAlertException("Invalid ID", getName(), "idinvalid");
        }

        if (resourceApiAuthorization.canManage(user)) {
            entity = write(identifiableObjectService::update, entity);
        } else {
            throw new UpdateAccessDeniedException("AccessDenied");
        }


        return ResponseEntity.ok()
            .headers(HeaderUtil.createEntityUpdateAlert(applicationName, true, getName(), entity.getId().toString()))
            .body(entity);
    }
}
