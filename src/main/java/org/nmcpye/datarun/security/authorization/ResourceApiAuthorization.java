package org.nmcpye.datarun.security.authorization;

import org.nmcpye.datarun.security.CurrentUserDetails;
import org.springframework.stereotype.Service;

/**
 * Coarse authorization for the inherited resource API surface.
 *
 * <p>Calling an inherited list read needs only a signed-in user; what it finds is the user's scope, filtered by the
 * access-filter services, and an empty scope finds nothing (200, an empty list). Writes, single reads, the
 * administrators' routes and the authoring list ({@code GET /api/v1/dataFormTemplates}) refuse a user whose scope is
 * empty (403), and generic writes need an administrator.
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
