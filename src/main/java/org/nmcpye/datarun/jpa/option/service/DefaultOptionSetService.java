package org.nmcpye.datarun.jpa.option.service;

import org.nmcpye.datarun.jpa.accessfilter.UserAccessService;
import org.nmcpye.datarun.jpa.common.DefaultJpaIdentifiableService;
import org.nmcpye.datarun.jpa.option.OptionSet;
import org.nmcpye.datarun.jpa.option.OptionSetInUseException;
import org.nmcpye.datarun.jpa.option.repository.OptionSetRepository;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Option sets. A delete is refused while live forms use the set, and else marks the set alone.
 */
@Service
@Primary
@Transactional
public class DefaultOptionSetService extends DefaultJpaIdentifiableService<OptionSet> implements OptionSetService {

    private final OptionSetRepository optionSetRepository;

    public DefaultOptionSetService(OptionSetRepository repository, CacheManager cacheManager,
                                   UserAccessService userAccessService) {
        super(repository, cacheManager, userAccessService);
        this.optionSetRepository = repository;
    }

    /**
     * A set is deleted only while no live form uses it; else 409, naming the forms. Deleting marks the set alone, as
     * an update of its {@code deleted_at}: its options stay as they are. It is not a removal of the entity, which
     * would mark its options too (a cascade) or leave them referring to a removed set, which Hibernate refuses at
     * flush.
     */
    @Override
    public void delete(OptionSet set) {
        List<OptionSetInUseException.Form> forms = optionSetRepository.findLiveFormsUsing(set.getId(), set.getUid())
            .stream().map(form -> new OptionSetInUseException.Form(form.getUid(), form.getName())).toList();
        if (!forms.isEmpty()) {
            throw new OptionSetInUseException(set.getUid(), forms);
        }
        optionSetRepository.findById(set.getId())
            .filter(stored -> !stored.isDeleted())
            .ifPresent(stored -> stored.setDeletedAt(Instant.now()));
    }

    @Override
    public void deleteByUid(String uid) {
        findByUid(uid).ifPresent(this::delete);
    }
}
