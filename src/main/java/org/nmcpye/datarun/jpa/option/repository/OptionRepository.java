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

    /** The id and uid of an option. */
    interface Identity {
        String getId();

        String getUid();
    }

    /** The options of sets other than {@code setId} whose id or uid is one of {@code identities}. */
    @Query("SELECT o.id AS id, o.uid AS uid FROM Option o " +
        "WHERE o.optionSet.id <> :setId AND (o.id IN :identities OR o.uid IN :identities)")
    List<Identity> findOfOtherSets(@Param("setId") String setId,
                                   @Param("identities") Collection<String> identities);

    //------------------OLD API----------------------
    // no-op
    @Override
    default void deleteByUid(String uid) {
    }

    @Override
    default void deleteAllByUidIn(Collection<String> uids) {
    }
}
