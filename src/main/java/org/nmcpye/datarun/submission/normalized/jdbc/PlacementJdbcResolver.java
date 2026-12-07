package org.nmcpye.datarun.submission.normalized.jdbc;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * The placement's reads of the configuration tables, after decision A3: the assignment's team, which a submission does
 * not store ({@link #teamsOfAssignments}), and what a stored value names by team, org unit or activity, by uid or id
 * (feed contract 4: {@link #teamIds}, {@link #orgUnitIds}, {@link #activityIds}). A submission's own placement comes
 * from the journal's API by id. It reads in the caller's transaction, through the template it is given.
 */
public final class PlacementJdbcResolver {

    private static final String ASSIGNMENT_TEAMS = """
        SELECT a.id, a.team_id FROM assignment a WHERE a.id IN (:ids)""";

    private static final String TEAMS = """
        SELECT t.id, t.uid FROM team t WHERE t.uid IN (:stored) OR t.id IN (:stored)""";

    private static final String ORG_UNITS = """
        SELECT o.id, o.uid FROM org_unit o WHERE o.uid IN (:stored) OR o.id IN (:stored)""";

    private static final String ACTIVITIES = """
        SELECT c.id, c.uid FROM activity c WHERE c.uid IN (:stored) OR c.id IN (:stored)""";

    private final NamedParameterJdbcTemplate jdbc;

    public PlacementJdbcResolver(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The teams of these assignments, by decision A3: each assignment's id that names one, to its team's id. */
    public Map<String, String> teamsOfAssignments(Collection<String> assignmentIds) {
        Map<String, String> teams = new HashMap<>();
        if (assignmentIds.isEmpty()) {
            return teams;
        }
        jdbc.query(ASSIGNMENT_TEAMS, new MapSqlParameterSource("ids", Set.copyOf(assignmentIds)),
            rs -> {
                teams.put(rs.getString("id"), rs.getString("team_id"));
            });
        return teams;
    }

    /** The teams these stored texts name by uid or by id: each text that names one, to its id. */
    public Map<String, String> teamIds(Collection<String> stored) {
        return ByUidOrId.ids(jdbc, TEAMS, stored);
    }

    /** The org units these stored texts name by uid or by id: each text that names one, to its id. */
    public Map<String, String> orgUnitIds(Collection<String> stored) {
        return ByUidOrId.ids(jdbc, ORG_UNITS, stored);
    }

    /** The activities these stored texts name by uid or by id: each text that names one, to its id. */
    public Map<String, String> activityIds(Collection<String> stored) {
        return ByUidOrId.ids(jdbc, ACTIVITIES, stored);
    }
}
