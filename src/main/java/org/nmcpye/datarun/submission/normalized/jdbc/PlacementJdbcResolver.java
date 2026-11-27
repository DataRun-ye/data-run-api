package org.nmcpye.datarun.submission.normalized.jdbc;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.HashMap;
import java.util.Map;

/**
 * Turns the uids a stored submission names its placement by into the ids of the rows they name ({@link Placement}),
 * after decision A3: the one place that knows which stored values make up a placement and how they resolve. A
 * revision's metadata stores them as {@code activity_uid}, {@code org_unit_uid} and {@code assignment_uid}
 * ({@code journal.submission_revision_metadata()}). The activity is the activity's id; the org unit is the subject; the
 * assignment is the one the work was done under, and the team is that assignment's team, read when the placement is
 * resolved: A3 stores no team, so the {@code team_uid} a submission still stores is not read. It reads in the caller's
 * transaction, through the template it is given, and keeps each resolution for its own life, which is one read of the
 * caller's.
 */
public final class PlacementJdbcResolver {

    private static final String RESOLVE = """
        SELECT (SELECT c.id FROM activity c WHERE c.uid = :activityUid) AS activity_id,
               (SELECT o.id FROM org_unit o WHERE o.uid = :orgUnitUid) AS org_unit_id,
               (SELECT a.id FROM assignment a WHERE a.uid = :assignmentUid) AS assignment_id,
               (SELECT a.team_id FROM assignment a WHERE a.uid = :assignmentUid) AS team_id""";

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

    private static String text(JsonNode metadata, String key) {
        JsonNode value = metadata == null ? null : metadata.get(key);
        return value == null || value.isNull() ? null : value.asText();
    }
}
