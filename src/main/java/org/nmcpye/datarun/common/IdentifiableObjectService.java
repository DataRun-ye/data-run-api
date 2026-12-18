package org.nmcpye.datarun.common;

import org.nmcpye.datarun.apiquery.QueryRequest;
import org.springframework.data.domain.Page;

import java.util.Optional;

/**
 * @author Hamza Assada 20/03/2025 (7amza.it@gmail.com)
 */
public interface IdentifiableObjectService<T extends IdentifiableObject<ID>, ID> {
    Class<T> getClazz();

    T saveWithRelations(T object);

    boolean existsByUid(String uid);

    Optional<T> findByUid(String uid);

    void deleteByUid(String uid);
//
//    boolean existsById(ID id);
//
//    Optional<T> findById(ID id);

//    void deleteById(ID id);

    Page<T> findAllByUser(QueryRequest queryRequest, String jsonQueryBody);

    /**
     * Save an object.
     *
     * @param object the entity to save.
     * @return the persisted entity.
     */
    T save(T object);

    /**
     * Updates a object.
     *
     * @param object the entity to update.
     * @return the persisted entity.
     */
    T update(T object);

    /**
     * Delete an object.
     *
     * @param object the entity to delete.
     */
    void delete(T object);

    Optional<T> findByIdOrUid(T entity);

    Optional<T> findByIdOrUid(String entity);

    /**
     * The entity with this id or uid, only when the current user's list of these entities ({@link #findAllByUser})
     * could hold it: its access rule, with every list option at its widest (disabled and deleted rows included).
     * Empty otherwise, as for an unknown id. An administrator finds any. The single read ({@code GET /{id}}) answers
     * with it, so it follows its list's access rule.
     */
    Optional<T> findReadableByIdOrUid(String idOrUid);
//    void preSaveHook(T object);
}
