package org.nmcpye.datarun.submission.normalized.jdbc;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Turns the login text a {@code Username} value names a user by into the user's id ({@code app_user.id}) (feed
 * contract 4), by the creator's rule: the user with exactly that login, else the one user whose login matches it
 * ignoring case; none when no login matches, or several do. Logins change, so new code names users by id, and login
 * text stays at this edge. The stored-submission reader states the same rule for a submission's creator until the
 * creator is stored by id. It reads in the caller's transaction, through the template it is given.
 */
public final class UserJdbcResolver {

    /** The logins given, each with the user id the rule finds for it, or NULL. */
    private static final String IDS = "SELECT t.login, " + userIdOf("t.login") + """
         AS id
        FROM (SELECT DISTINCT x.login FROM unnest(CAST(ARRAY[:logins] AS text[])) AS x(login)) t""";

    private final NamedParameterJdbcTemplate jdbc;

    public UserJdbcResolver(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The rule as an SQL expression over a login expression: the user's id, or NULL.
     *
     * @param login an SQL expression yielding login text: a column reference of the statement, never a value
     */
    private static String userIdOf(String login) {
        return "coalesce((SELECT u.id FROM app_user u WHERE u.login = " + login + "),\n"
            + "         (SELECT CASE WHEN count(*) = 1 THEN min(u.id) END FROM app_user u\n"
            + "          WHERE lower(u.login) = lower(" + login + ")))";
    }

    /** The users these logins name, by the rule: each login that names one, to the user's id. */
    public Map<String, String> ids(Collection<String> logins) {
        if (logins.isEmpty()) {
            return Map.of();
        }
        Map<String, String> ids = new HashMap<>();
        jdbc.query(IDS, Map.of("logins", Set.copyOf(logins)), rs -> {
            String id = rs.getString("id");
            if (id != null) {
                ids.put(rs.getString("login"), id);
            }
        });
        return ids;
    }
}
