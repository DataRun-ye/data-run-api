package org.nmcpye.datarun.submission.normalized.jdbc;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Turns the uids a stored submission names its placement by into the ids of the rows they name ({@link Placement}),
 * after decision A3: the one place that knows which stored values make up a placement and how they resolve. A
 * revision's metadata stores them as {@code activity_uid}, {@code org_unit_uid} and {@code assignment_uid}
 * ({@code journal.submission_revision_metadata()}). The activity is the activity's id; the org unit is the subject; the
 * assignment is the one the work was done under, and the team is that assignment's team, read when the placement is
 * resolved: A3 stores no team, so the {@code team_uid} a submission still stores is not read. It reads in the caller's
 * transaction, through the template it is given, and keeps each resolution for its own life, which is one read of the
 * caller's.
 *
 * <p>The same tables hold what a stored value names by team, org unit or activity (feed contract 4): {@link #teamIds},
 * {@link #orgUnitIds} and {@link #activityIds} turn the uids or ids such values hold into ids.</p>
 */
public final class PlacementJdbcResolver {

    private static final String RESOLVE = """
        SELECT (SELECT c.id FROM activity c WHERE c.uid = :activityUid) AS activity_id,
               (SELECT o.id FROM org_unit o WHERE o.uid = :orgUnitUid) AS org_unit_id,
               (SELECT a.id FROM assignment a WHERE a.uid = :assignmentUid) AS assignment_id,
               (SELECT a.team_id FROM assignment a WHERE a.uid = :assignmentUid) AS team_id""";

    private static final String ASSIGNMENT_TEAMS = """
        SELECT a.id, a.team_id FROM assignment a WHERE a.id IN (:ids)""";

    private static final String TEAMS = """
        SELECT t.id, t.uid FROM team t WHERE t.uid IN (:stored) OR t.id IN (:stored)""";

    private static final String ORG_UNITS = """
        SELECT o.id, o.uid FROM org_unit o WHERE o.uid IN (:stored) OR o.id IN (:stored)""";

    private static final String ACTIVITIES = """
        SELECT c.id, c.uid FROM activity c WHERE c.uid IN (:stored) OR c.id IN (:stored)""";

    /** The uids a placement is stored by. */
    private record StoredPlacement(String activityUid, String orgUnitUid, String assignmentUid) {
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final Map<StoredPlacement, Placement> resolved = new HashMap<>();

    public PlacementJdbcResolver(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The placement a revision's metadata names; a uid that names nothing, or none stored, leaves its part missing: the
     * subject when the org unit names none, the assignment and its team when the assignment names none.
     */
    public Placement ofRevision(JsonNode metadata) {
        StoredPlacement stored = new StoredPlacement(text(metadata, "activity_uid"), text(metadata, "org_unit_uid"),
            text(metadata, "assignment_uid"));
        return resolved.computeIfAbsent(stored, this::resolve);
    }

    private Placement resolve(StoredPlacement stored) {
        return jdbc.queryForObject(RESOLVE, new MapSqlParameterSource()
                .addValue("activityUid", stored.activityUid())
                .addValue("orgUnitUid", stored.orgUnitUid())
                .addValue("assignmentUid", stored.assignmentUid()),
            (rs, n) -> {
                String orgUnitId = rs.getString("org_unit_id");
                return new Placement(rs.getString("activity_id"), orgUnitId == null ? null : Placement.ORG_UNIT,
                    orgUnitId, rs.getString("assignment_id"), rs.getString("team_id"));
            });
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

    private static String text(JsonNode metadata, String key) {
        JsonNode value = metadata == null ? null : metadata.get(key);
        return value == null || value.isNull() ? null : value.asText();
    }
}
