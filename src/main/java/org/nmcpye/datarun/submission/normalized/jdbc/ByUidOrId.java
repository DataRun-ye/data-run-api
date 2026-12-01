package org.nmcpye.datarun.submission.normalized.jdbc;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * The edge where a stored value naming a row by uid or by id becomes that row's id, for the readers of this package
 * that own the row's table: a stored reference may hold either, and installed phones send uids.
 */
final class ByUidOrId {

    private ByUidOrId() {
    }

    /**
     * Each text that is a row's uid or id, to that row's id; a text naming no row has no entry.
     *
     * @param statement reads {@code id} and {@code uid} of the rows whose uid or id is in {@code :stored}
     */
    static Map<String, String> ids(NamedParameterJdbcTemplate jdbc, String statement, Collection<String> stored) {
        if (stored.isEmpty()) {
            return Map.of();
        }
        Set<String> texts = Set.copyOf(stored);
        Map<String, String> ids = new HashMap<>();
        jdbc.query(statement, Map.of("stored", texts), rs -> {
            String id = rs.getString("id");
            String uid = rs.getString("uid");
            if (texts.contains(id)) {
                ids.put(id, id);
            }
            if (uid != null && texts.contains(uid)) {
                ids.put(uid, id);
            }
        });
        return ids;
    }
}
