package org.nmcpye.datarun.jpa.option.repository;

import jakarta.transaction.Transactional;
import org.nmcpye.datarun.jpa.common.JpaIdentifiableRepository;
import org.nmcpye.datarun.jpa.option.OptionSet;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * @author Hamza Assada
 * @since 10/09/2024
 */
@Repository
//@JaversSpringDataAuditable
public interface OptionSetRepository
    extends JpaIdentifiableRepository<OptionSet> {
    Optional<OptionSet> findByNameIgnoreCase(String name);

    /** A form, by its uid and name. */
    interface FormNamed {
        String getUid();

        String getName();
    }

    /**
     * The forms not deleted that name the set in any of their versions, by uid: a field names it, or the data element
     * a field is. Phones read every version of their forms, the older ones included, so each one counts.
     */
    @Query(value = """
        SELECT t.uid AS uid, t.name AS name
        FROM data_template t
        WHERE t.deleted IS NOT TRUE
          AND EXISTS (
            SELECT 1
            FROM data_template_version v
            CROSS JOIN LATERAL jsonb_array_elements(
                CASE WHEN jsonb_typeof(v.fields) = 'array' THEN v.fields ELSE CAST('[]' AS jsonb) END) AS f(field)
            LEFT JOIN data_element de ON de.uid = f.field ->> 'id'
            WHERE v.data_template_id = t.id
              AND (f.field ->> 'optionSet' = :setUid OR de.option_set_id = :setId))
        ORDER BY t.uid
        """, nativeQuery = true)
    List<FormNamed> findLiveFormsUsing(@Param("setId") String setId, @Param("setUid") String setUid);

    @Query("SELECT os FROM OptionSet os " +
        "WHERE (:includeDeleted = true OR os.deletedAt IS NULL) " +
        "  AND (:code IS NULL OR os.code = :code)")
    Optional<OptionSet> findByCodeIncludeDeleted(@Param("code") String code,
                                                 @Param("includeDeleted") boolean includeDeleted);

    @Query("SELECT os FROM OptionSet os " +
        "WHERE (:includeDeleted = true OR os.deletedAt IS NULL) " +
        "  AND (os.id = :id OR os.uid = :id)")
    Optional<OptionSet> findByUidIncludeDeleted(@Param("id") String id,
                                                 @Param("includeDeleted") boolean includeDeleted);

    @Modifying(clearAutomatically = true)
    @Transactional
    @Query("UPDATE OptionSet os SET os.deletedAt = CURRENT_TIMESTAMP WHERE (os.id = :id OR os.uid = :id) AND os.deletedAt IS NULL")
    int softDeleteOptionSetById(@Param("id") String id);

    @Modifying(clearAutomatically = true)
    @Transactional
    @Query("UPDATE OptionSet os SET os.deletedAt = NULL WHERE (os.id = :id OR os.uid = :id) AND os.deletedAt IS NOT NULL")
    int undeleteOptionSetById(@Param("id") String id);
}
