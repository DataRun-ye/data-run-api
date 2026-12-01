package org.nmcpye.datarun.security;

import org.hibernate.validator.internal.constraintvalidators.bv.EmailValidator;
import org.nmcpye.datarun.jpa.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * Authenticate a user from the database.
 */
@Component("userDetailsService")
public class DomainUserDetailsService implements UserDetailsService {

    private static final Logger LOG = LoggerFactory.getLogger(DomainUserDetailsService.class);

    private final UserRepository userRepository;
    private final CurrentUserDetailsService currentUserDetailsService;

    public DomainUserDetailsService(UserRepository userRepository, CurrentUserDetailsService currentUserDetailsService) {
        this.userRepository = userRepository;
        this.currentUserDetailsService = currentUserDetailsService;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(final String login) {
        LOG.debug("Authenticating {}", login);

        if (new EmailValidator().isValid(login, null)) {
            return userRepository
                .findOneWithAuthoritiesByEmailIgnoreCase(login)
                .map(currentUserDetailsService::createUserDetails)
                .orElseThrow(() -> new UsernameNotFoundException("User with email " + login + " was not found in the database"));
        }
        String lowercaseLogin = login.toLowerCase(Locale.ENGLISH);
        final var userLogin = userRepository.findOneWithAuthoritiesByLogin(lowercaseLogin);

        return userLogin.map(currentUserDetailsService::createUserDetails)
            .orElseThrow(() -> new UsernameNotFoundException("User " + lowercaseLogin + " was not found in the database"));
    }

    /**
     * The user with this durable id ({@code app_user.id}), built as {@link #loadUserByUsername} builds a user: with
     * their authorities and access, and refused when not activated. A held release replays an upload as its uploader,
     * found so.
     *
     * @throws UsernameNotFoundException when no user has the id
     */
    @Transactional(readOnly = true)
    public UserDetails loadUserById(final String id) {
        return userRepository.findOneWithAuthoritiesById(id)
            .map(currentUserDetailsService::createUserDetails)
            .orElseThrow(() -> new UsernameNotFoundException("User with id " + id + " was not found in the database"));
    }
}
