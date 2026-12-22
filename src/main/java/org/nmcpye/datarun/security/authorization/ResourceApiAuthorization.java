package org.nmcpye.datarun.security.authorization;

import org.nmcpye.datarun.security.CurrentUserDetails;
import org.springframework.stereotype.Service;

/**
 * Coarse authorization for the inherited resource API surface.
 *
 * <p>Entity-specific read filtering remains owned by the access-filter services.
 */
@Service
public class ResourceApiAuthorization {

    /**
     * Whether the user's scope can hold anything: an administrator, or a member of at least one enabled team of an
     * enabled activity. {@link CurrentUserDetails#getUserTeamsUIDs()} holds only those teams, so a user whose teams
     * are all disabled, or all in disabled activities, has an empty scope, as a user without a team has.
     */
    public boolean hasScope(CurrentUserDetails user) {
        return user != null
            && (user.isSuper()
                || (user.getUserTeamsUIDs() != null && !user.getUserTeamsUIDs().isEmpty()));
    }

    public boolean canManage(CurrentUserDetails user) {
        return user != null && user.isSuper();
    }
}
