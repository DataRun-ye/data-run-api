package org.nmcpye.datarun.jpa.option.repository;

import org.nmcpye.datarun.jpa.common.JpaIdentifiableRepository;
import org.nmcpye.datarun.jpa.option.Option;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

/**
 * @author Hamza Assada
 * @since 30/06/2025
 */
@SuppressWarnings("unused")
@Repository
public interface OptionRepository
    extends JpaIdentifiableRepository<Option> {
    @Query("SELECT o FROM Option o " +
        "WHERE (o.optionSet.id = :setId OR o.optionSet.uid = :setId) " +
        "  AND (:includeDeleted = true OR o.deletedAt IS NULL) " +
        "ORDER BY o.sortOrder")
    List<Option> findByOptionSetIdIncludingDeleted(@Param("setId") String setId,
        @Param("includeDeleted") boolean includeDeleted);

    /** Every option of the set, live and removed. */
    List<Option> findAllByOptionSetId(String setId);

    //------------------OLD API----------------------
    // no-op
    @Override
    default void deleteByUid(String uid) {
    }

    @Override
    default void deleteAllByUidIn(Collection<String> uids) {
    }
}
