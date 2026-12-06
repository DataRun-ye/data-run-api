package org.nmcpye.datarun.jpa.user.repository;

import org.nmcpye.datarun.jpa.common.JpaIdentifiableRepository;
import org.nmcpye.datarun.jpa.user.User;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for the {@link User} entity.
 */
@Repository
//public interface UserRepository extends BaseJpaIdentifiableRepository<User, Long> {
public interface UserRepository
    extends JpaIdentifiableRepository<User> {
    String USERS_BY_LOGIN_CACHE = "usersByLogin";

    String USERS_BY_EMAIL_CACHE = "usersByEmail";

    /// ////
    @Override
    default List<User> findAllByCodeIn(Collection<String> codes) {
        return Collections.emptyList();
    }

    @Override
    default Boolean existsByCode(String code) {
        return false;
    }


    @Override
    default Optional<User> findFirstByCode(String code) {
        return Optional.empty();
    }

    @Override
    default Optional<User> findFirstByName(String name) {
        return Optional.empty();
    }

    default List<User> findByNameLike(String name) {
        return Collections.emptyList();
    }

    /// /////
    Optional<User> findOneByActivationKey(String activationKey);

    List<User> findAllByActivatedIsFalseAndActivationKeyIsNotNullAndCreatedDateBefore(Instant dateTime);

    Optional<User> findOneByResetKey(String resetKey);

    Optional<User> findOneByEmailIgnoreCase(String email);

    @EntityGraph(attributePaths = "authorities")
    Optional<User> findOneByLogin(String login);

    List<User> findByLoginIn(Collection<String> logins);

    @EntityGraph(attributePaths = "authorities")
    @Cacheable(cacheNames = USERS_BY_LOGIN_CACHE)
    Optional<User> findOneWithAuthoritiesByLogin(String login);

    @EntityGraph(attributePaths = "authorities")
    @Cacheable(cacheNames = USERS_BY_EMAIL_CACHE)
    Optional<User> findOneWithAuthoritiesByEmailIgnoreCase(String email);

    /** By durable id, for a held release's uploader; not cached, so no cache has a key to clear. */
    @EntityGraph(attributePaths = "authorities")
    Optional<User> findOneWithAuthoritiesById(String id);

    /**
     * The login of the user with this id, without loading the account: how the old ETL names the user of a
     * submission's head ({@code CurrentSubmissionReader}). Not cached.
     */
    @Query("SELECT u.login FROM User u WHERE u.id = :id")
    Optional<String> findLoginById(@Param("id") String id);

    Page<User> findAllByIdNotNullAndActivatedIsTrue(Pageable pageable);
}
