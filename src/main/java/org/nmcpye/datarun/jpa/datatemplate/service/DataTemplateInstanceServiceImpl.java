package org.nmcpye.datarun.jpa.datatemplate.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.nmcpye.datarun.common.exceptions.IllegalQueryException;
import org.nmcpye.datarun.common.feedback.ErrorCode;
import org.nmcpye.datarun.common.uidgenerate.CodeGenerator;
import org.nmcpye.datarun.jpa.datatemplate.DataTemplate;
import org.nmcpye.datarun.jpa.datatemplate.TemplateVersion;
import org.nmcpye.datarun.jpa.datatemplate.dto.DataTemplateInstanceDto;
import org.nmcpye.datarun.jpa.datatemplate.mapper.DataTemplateMapper;
import org.nmcpye.datarun.jpa.datatemplate.mapper.FormJpaTemplateVersionMapper;
import org.nmcpye.datarun.jpa.datatemplate.repository.DataTemplateRepository;
import org.nmcpye.datarun.jpa.datatemplate.repository.TemplateVersionRepository;
import org.nmcpye.datarun.jpa.datatemplategenerator.TemplateElementGeneratorService;
import org.nmcpye.datarun.jpa.datatemplate.dto.FormTemplateVersionDto;
import org.nmcpye.datarun.apiquery.QueryRequest;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/// Service Implementation for managing [DataTemplate].
@Service
@Primary
@Transactional
@Slf4j
@RequiredArgsConstructor
public class DataTemplateInstanceServiceImpl
    implements DataTemplateInstanceService {
    private final DataTemplateService dataTemplateService;
    private final DataTemplateRepository dataTemplateRepository;
    private final FormJpaTemplateVersionMapper jpaVersionMapper;

    private final TemplateVersionRepository jpaTemplateVersionRepository;
    private final DataTemplateMapper dataTemplateMapper;
    private final TemplateElementGeneratorService elementGeneratorService;
    /**
     * Create a brand-new TemplateVersion and atomically flip the DataTemplate latest pointer to it.
     * Uses a PESSIMISTIC_WRITE lock on the DataTemplate to avoid concurrent versionNumber races.
     */
    private DataTemplateInstanceDto persistNewVersion(
        DataTemplateInstanceDto dto) {
        log.debug("Create new template version for template uid={}", dto.getUid());

        // Build domain object from DTO (this does not touch DB yet)
        DataTemplate incomingTemplate = dataTemplateMapper.fromInstanceDto(dto);

        // Try to lock existing DataTemplate for write (or create new)
        DataTemplate template = dataTemplateRepository
            .findByUidForWrite(incomingTemplate.getUid())
            .map(existing -> {
                // existing: bump version number in memory; we'll persist later
                existing.setVersionNumber(existing.getVersionNumber() + 1);
                existing.setVersionUid(CodeGenerator.generateUid());
                existing.setLabel(incomingTemplate.getLabel());
                existing.setName(incomingTemplate.getName());
                existing.setDescription(incomingTemplate.getDescription());
                existing.setCode(incomingTemplate.getCode());
                return existing;
            })
            .orElseGet(() -> {
                // new template: initialize versionNumber = 1 and persist to obtain DB identity
                // so that TemplateVersion can reference the persisted DataTemplate (FK)
                incomingTemplate.setVersionNumber(1);
                incomingTemplate.setVersionUid(CodeGenerator.generateUid());
                return dataTemplateRepository.persist(incomingTemplate);
            });

        final int newVersionNumber = template.getVersionNumber();
        final String newVersionUid = template.getVersionUid();
        log.debug("Using versionNumber, versionUid={}:{} for template uid={}", newVersionNumber, newVersionUid, template.getUid());

        // Build TemplateVersion entity (immutable version snapshot)
        TemplateVersion version = jpaVersionMapper.fromInstanceDto(dto);
        // override fields that must come from DB logic
        version.setVersionNumber(newVersionNumber);
        version.setUid(newVersionUid);
        version.setTemplateUid(template.getUid());
        version.setDataTemplate(template); // set FK

        // Persist the TemplateVersion
        TemplateVersion persistedVersion = jpaTemplateVersionRepository.persist(version);
        log.debug("Persisted TemplateVersion uid={} for template uid={}", persistedVersion.getUid(), template.getUid());

        // Update the DataTemplate latest-pointer fields and persist the change
        // versionNumber is already set earlier (bumped or 1).
//        template.setVersionUid(persistedVersion.getUid());
        DataTemplate mergedTemplate = dataTemplateRepository.merge(template);

        log.debug("Updated DataTemplate uid={} latest versionUid={} versionNumber={}",
            mergedTemplate.getUid(), mergedTemplate.getVersionUid(), mergedTemplate.getVersionNumber());

        log.info("Successfully created new TemplateVersion uid={} for DataTemplate uid={}",
            persistedVersion.getUid(), mergedTemplate.getUid());

        // both saved, Build and return DTO combining template + version snapshot
        return dataTemplateMapper.toInstanceDto(
            dataTemplateMapper.toDto(mergedTemplate),
            jpaVersionMapper.toDto(persistedVersion)
        );
    }

    @Override
    public Page<DataTemplateInstanceDto> findAllByUser(QueryRequest queryRequest, String jsonQueryBody) {
        // load only lightweight masters
        Page<DataTemplate> masters = dataTemplateService.findAllByUser(queryRequest, jsonQueryBody);
        // batch-load versions
        List<String> ids = masters.stream()
            .map(DataTemplate::getVersionUid)
            .toList();

        Map<String, FormTemplateVersionDto> versions = jpaTemplateVersionRepository.findAllByUidIn(ids).stream()
            .map(jpaVersionMapper::toDto)
            .collect(Collectors.toMap(FormTemplateVersionDto::getTemplateUid, Function.identity()));

        return masters.map(m -> dataTemplateMapper.toInstanceDto(dataTemplateMapper.toDto(m),
            Optional.ofNullable(versions.get(m.getUid())).orElseThrow(
                () -> new IllegalQueryException(ErrorCode.E1120, m.getUid())
            )));
    }

    // allEntries: these caches are keyed by uids and numbers, never by the DTO
    // argument, so a key-based eviction kept the previous version as current
    // for up to the cache lifetime after a publish.
    @CacheEvict(cacheNames = {
        DataTemplateRepository.TEMPLATE_BY_UID_CACHE,
        TemplateVersionResolver.TEMPLATE_VERSION_CONTEXT_CACHE,
        TemplateVersionRepository.TEMPLATE_UID_VERSION_UID_JPA_CACHE,
        TemplateVersionRepository.TEMPLATE_UID_VERSION_NO_JPA_CACHE,
        TemplateVersionRepository.TEMPLATE_UID_LATEST_VERSION_JPA_CACHE,
    }, allEntries = true)
    @Override
    public DataTemplateInstanceDto publishVersion(
        DataTemplateInstanceDto dataTemplateInstanceDto) {
        final var saved = persistNewVersion(dataTemplateInstanceDto);
        elementGeneratorService.generate(saved.getUid(), saved.getVersionUid());
        return saved;
    }

    @Override
    public boolean existsByUid(String uid) {
        return findLatestByTemplate(uid).isPresent();
    }

    @Override
    public Optional<DataTemplateInstanceDto> findByUid(String uid) {
        return findLatestByTemplate(uid);
    }

    /** The list is the templates' list, so the single read asks the templates' rule. */
    @Override
    public Optional<DataTemplateInstanceDto> findReadableByUid(String uid) {
        return findLatestByTemplate(uid)
            .filter(found -> dataTemplateService.findReadableByIdOrUid(uid)
                .filter(template -> uid.equals(template.getUid()))
                .isPresent());
    }

    @CacheEvict(cacheNames = {
        DataTemplateRepository.TEMPLATE_BY_UID_CACHE,
    })
    @Override
    public void deleteByUid(String uid) {
        dataTemplateService.deleteByUid(uid);
    }

    @Override
    public Optional<DataTemplateInstanceDto> findLatestByTemplate(String templateUid) {
        final var template = dataTemplateService.findByUid(templateUid).map(dataTemplateMapper::toDto);
        final var version = jpaTemplateVersionRepository.findTopByTemplateUidOrderByVersionNumberDesc(templateUid)
            .map(jpaVersionMapper::toDto);
        if (template.isEmpty() || version.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(dataTemplateMapper.toInstanceDto(template.get(), version.get()));
    }

    @Override
    public Optional<DataTemplateInstanceDto> findByTemplateAndVersionUid(String templateUid,
                                                                         String versionUid) {
        final var template = dataTemplateService.findByUid(templateUid).map(dataTemplateMapper::toDto);
        final var version = jpaTemplateVersionRepository.findByTemplateUidAndUid(templateUid, versionUid)
            .map(jpaVersionMapper::toDto);

        if (template.isEmpty() || version.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(dataTemplateMapper.toInstanceDto(template.get(), version.get()));
    }

    @Override
    public Optional<DataTemplateInstanceDto> findByTemplateAndVersionNo(String templateUid, Integer versionNumber) {
        final var template = dataTemplateService.findByUid(templateUid).map(dataTemplateMapper::toDto);
        final var version =
            jpaTemplateVersionRepository.findByTemplateUidAndVersionNumber(templateUid, versionNumber)
                .map(jpaVersionMapper::toDto);

        if (template.isEmpty() || version.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(dataTemplateMapper.toInstanceDto(template.get(), version.get()));
    }

}
