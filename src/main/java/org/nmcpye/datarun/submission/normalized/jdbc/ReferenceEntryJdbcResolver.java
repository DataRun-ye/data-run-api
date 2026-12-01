package org.nmcpye.datarun.submission.normalized.jdbc;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.Collection;
import java.util.Map;

/**
 * Turns the uids or ids a stored value names list entries by ({@code Reference} fields, which phones fill with an
 * entry's uid) into the entries' ids: the one read of {@code reference_entry} by new code (feed contract 4). It reads
 * in the caller's transaction, through the template it is given.
 */
public final class ReferenceEntryJdbcResolver {

    private static final String ENTRIES = """
        SELECT r.id, r.uid FROM reference_entry r WHERE r.uid IN (:stored) OR r.id IN (:stored)""";

    private final NamedParameterJdbcTemplate jdbc;

    public ReferenceEntryJdbcResolver(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The list entries these stored texts name by uid or by id: each text that names one, to its id. */
    public Map<String, String> ids(Collection<String> stored) {
        return ByUidOrId.ids(jdbc, ENTRIES, stored);
    }
}
