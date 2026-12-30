package org.nmcpye.datarun.jpa.option.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.nmcpye.datarun.jpa.accessfilter.UserAccessService;
import org.nmcpye.datarun.jpa.common.DefaultJpaIdentifiableService;
import org.nmcpye.datarun.jpa.option.Option;
import org.nmcpye.datarun.jpa.option.OptionListRule;
import org.nmcpye.datarun.jpa.option.OptionListRule.Placed;
import org.nmcpye.datarun.jpa.option.OptionListRule.Requested;
import org.nmcpye.datarun.jpa.option.OptionListRule.Stored;
import org.nmcpye.datarun.jpa.option.OptionSet;
import org.nmcpye.datarun.jpa.option.OptionSetInUseException;
import org.nmcpye.datarun.jpa.option.repository.OptionRepository;
import org.nmcpye.datarun.jpa.option.repository.OptionSetRepository;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Option sets. A save holds exactly the options its body lists, by {@link OptionListRule}; a delete is refused while
 * live forms use the set.
 */
@Service
@Primary
@Transactional
public class DefaultOptionSetService extends DefaultJpaIdentifiableService<OptionSet> implements OptionSetService {

    private final OptionSetRepository optionSetRepository;
    private final OptionRepository optionRepository;

    @PersistenceContext
    private EntityManager entityManager;

    public DefaultOptionSetService(OptionSetRepository repository, CacheManager cacheManager,
                                   UserAccessService userAccessService, OptionRepository optionRepository) {
        super(repository, cacheManager, userAccessService);
        this.optionSetRepository = repository;
        this.optionRepository = optionRepository;
    }

    /**
     * Every save of a set, new or existing, comes here ({@link #update} after it finds the stored set). The body's
     * options are judged against the stored ones: the options the save leaves out are removed first, then the set and
     * its listed options are written, so a new option may take the code a removed one held.
     */
    @Override
    public OptionSet save(OptionSet set) {
        Optional<OptionSet> stored = Optional.ofNullable(set.getId()).flatMap(optionSetRepository::findById);
        Map<String, Option> storedOptions = stored.isEmpty() ? Map.of()
            : optionRepository.findAllByOptionSetId(set.getId()).stream()
            .collect(Collectors.toMap(Option::getId, Function.identity()));
        List<Option> listed = set.getOptions();

        OptionListRule.Result result = OptionListRule.apply(
            storedOptions.values().stream().map(DefaultOptionSetService::stored).toList(),
            listed.stream().map(DefaultOptionSetService::requested).toList());

        stored.ifPresent(storedSet -> remove(storedSet, result.removes(), storedOptions));

        List<Option> placed = new ArrayList<>();
        for (int index = 0; index < listed.size(); index++) {
            placed.add(place(listed.get(index), result.options().get(index)));
        }
        set.setOptions(placed);
        return super.save(set);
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

    /** The removed options leave the stored set and are marked removed before anything else is written. */
    private void remove(OptionSet storedSet, List<Stored> removes, Map<String, Option> storedOptions) {
        if (removes.isEmpty()) {
            return;
        }
        Set<String> ids = removes.stream().map(Stored::id).collect(Collectors.toSet());
        storedSet.getOptions().removeIf(option -> ids.contains(option.getId()));
        ids.forEach(id -> optionRepository.delete(storedOptions.get(id)));
        entityManager.flush();
    }

    /**
     * The body's option as the set holds it after the save: a stored option keeps its id, uid and code, and each takes
     * the description and properties the rule gives it.
     */
    private static Option place(Option option, Placed placed) {
        if (placed.keeps() != null) {
            option.setId(placed.keeps().id());
            option.setUid(placed.keeps().uid());
        }
        option.setCode(placed.code());
        option.setDescription(placed.description());
        option.setProperties(placed.properties());
        return option;
    }

    private static Stored stored(Option option) {
        return new Stored(option.getId(), option.getUid(), option.getCode(), option.getDescription(),
            option.getProperties(), option.isDeleted());
    }

    private static Requested requested(Option option) {
        return new Requested(option.getId(), option.getUid(), option.getCode(), option.namesDescription(),
            option.getDescription(), option.namesProperties(), option.getProperties());
    }
}
