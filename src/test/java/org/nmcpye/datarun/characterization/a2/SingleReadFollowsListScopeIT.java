package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ADMIN;
import static org.nmcpye.datarun.characterization.a2.A2Seed.DELETER;
import static org.nmcpye.datarun.characterization.a2.A2Seed.EDITOR;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_3;
import static org.nmcpye.datarun.characterization.a2.A2Seed.NO_TEAM;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * A fitness test of the v1 read routes: every resource with a single read, {@code GET <path>/{id}} as MVC maps it,
 * finds a row for a non-administrator exactly when that user's list of the resource, {@code GET <path>} with every
 * option at its widest (disabled and deleted rows included), holds it. Any other row answers 404, or 403 where the
 * resource is an administrator's alone. An administrator reads every row. The rows are those the administrator's list
 * returns (its first page), from the A2 seed and {@link ReadScopeSeed}, for users of every kind: field users of two
 * teams, a supervisor whose team manages another, a holder of delete, and a user without a team.
 *
 * <p>A new single read fails here until its list is known: it needs a {@code GET} list at its own path, or an entry in
 * {@link #ADMIN_ONLY_SINGLE_READS}, with the decision that made it an administrator's.</p>
 */
class SingleReadFollowsListScopeIT extends A2GoldenSupport {

    /** A path ending in one path variable, with no other: a single read. */
    private static final Pattern SINGLE_READ = Pattern.compile("^(/api/(?:v1|custom)/[^{}]*)/\\{[^/{}]+}$");

    /**
     * Single reads only an administrator may call while their list serves other users too, each with its decision:
     * submissions by id are admin only since 6.5.5 (DataSubmissionResource#getById). (Their generic list answers 500
     * on develop already to a user who holds an edit grant: DataSubmissionFilter names an attribute the entity lacks.)
     */
    private static final Set<String> ADMIN_ONLY_SINGLE_READS = Set.of(
        "/api/v1/dataSubmission/{id}", "/api/custom/dataSubmission/{id}");

    private static final List<String> USERS = List.of(FIELD_1, FIELD_3, EDITOR, DELETER, NO_TEAM);
    /** Enough rows to meet every seeded one, few enough to keep the test short. */
    private static final int ROWS = 60;
    private static final String UNKNOWN = "a2Unknown01";
    /** What {@link #listedFor} answers for a list the user may not read at all. */
    private static final Set<String> REFUSED = Set.of("<refused>");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @BeforeAll
    void seedEveryResource() {
        ReadScopeSeed.ensure(jdbc, transactionManager);
    }

    @Test
    void everySingleReadFindsExactlyTheRowsItsListFinds() throws Exception {
        Map<String, String> singleReads = singleReads();
        Set<String> lists = getRoutes();
        assertThat(singleReads).as("the v1 single reads MVC maps").isNotEmpty();

        List<String> failures = new ArrayList<>();
        Map<String, String> coverage = new TreeMap<>();
        for (Map.Entry<String, String> route : singleReads.entrySet()) {
            String pattern = route.getKey();
            String path = route.getValue();
            if (!lists.contains(path)) {
                failures.add(pattern + ": no GET list at " + path);
                continue;
            }
            List<String> rows = rowIds(readAs(get(path).param("page", "0").param("size", String.valueOf(ROWS))
                .param("includeDisabled", "true").param("includeDeleted", "true"), ADMIN));
            Map<String, Set<String>> listed = new TreeMap<>();
            for (String login : USERS) {
                // An administrator's single read answers 403 whatever the list holds; its list is not read.
                listed.put(login, ADMIN_ONLY_SINGLE_READS.contains(pattern) ? REFUSED : listedFor(path, login));
            }
            boolean administratorsOnly = ADMIN_ONLY_SINGLE_READS.contains(pattern)
                || listed.values().stream().allMatch(REFUSED::equals);
            if (rows.isEmpty()) {
                if (!administratorsOnly) {
                    failures.add(pattern + ": no row to read; seed one");
                    continue;
                }
                // An administrator's resource with no row now: nobody else reads even an unknown id.
                rows = List.of(UNKNOWN);
            }
            int found = 0;
            int refused = 0;
            for (String row : rows) {
                int admin = statusAs(get(path + "/" + row), ADMIN);
                if (admin != (row.equals(UNKNOWN) ? 404 : 200)) {
                    failures.add(pattern + " " + row + " as the administrator: " + admin);
                }
            }
            for (String login : USERS) {
                for (String row : rows) {
                    int status = statusAs(get(path + "/" + row), login);
                    boolean inList = listed.get(login).contains(row);
                    boolean expected = ADMIN_ONLY_SINGLE_READS.contains(pattern) ? status == 403
                        : inList ? status == 200 : (status == 404 || status == 403);
                    if (!expected) {
                        failures.add(pattern + " " + row + " as " + login + ": " + status
                            + (inList ? ", though the list holds it" : ", though the list does not hold it"));
                    }
                    if (status == 200) {
                        found++;
                    } else {
                        refused++;
                    }
                }
            }
            coverage.put(pattern, rows.size() + " rows: " + found + " found, " + refused + " refused");
        }

        coverage.forEach((pattern, counts) -> System.out.println("[single read] " + pattern + " " + counts));
        assertThat(failures).isEmpty();
    }

    // ---------------------------------------------------------------- fixture

    /** Every v1 single read MVC maps, with the path of its list. */
    private Map<String, String> singleReads() {
        Map<String, String> reads = new TreeMap<>();
        handlerMapping.getHandlerMethods().forEach((info, method) -> {
            if (isGet(info)) {
                for (String pattern : info.getPatternValues()) {
                    var matcher = SINGLE_READ.matcher(pattern);
                    if (matcher.matches()) {
                        reads.put(pattern, matcher.group(1));
                    }
                }
            }
        });
        return reads;
    }

    /** Every path a GET route maps without a parameter in its path. */
    private Set<String> getRoutes() {
        Set<String> paths = new TreeSet<>();
        handlerMapping.getHandlerMethods().forEach((info, method) -> {
            if (isGet(info)) {
                info.getPatternValues().stream().filter(pattern -> !pattern.contains("{")).forEach(paths::add);
            }
        });
        return paths;
    }

    private static boolean isGet(RequestMappingInfo info) {
        Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
        return methods.isEmpty() || methods.contains(RequestMethod.GET);
    }

    /** The ids the user's list holds, every option at its widest; {@link #REFUSED} when the user may not read it. */
    private Set<String> listedFor(String path, String login) throws Exception {
        MockHttpServletResponse response = read(get(path).param("paged", "false")
            .param("includeDisabled", "true").param("includeDeleted", "true"), login);
        if (response.getStatus() == 403) {
            return REFUSED;
        }
        assertThat(response.getStatus()).as(path + " as " + login).isEqualTo(200);
        return new HashSet<>(rowIds(json.readTree(response.getContentAsString(StandardCharsets.UTF_8))));
    }

    /**
     * The ids of a list's rows, by which the single read finds each: its uid, else its id, else its name (an
     * authority). A list answers a plain array, or an object holding the rows in its one array field.
     */
    private static List<String> rowIds(JsonNode answer) {
        JsonNode rows = answer;
        if (!answer.isArray()) {
            rows = null;
            for (Iterator<JsonNode> fields = answer.elements(); fields.hasNext(); ) {
                JsonNode field = fields.next();
                if (field.isArray()) {
                    rows = field;
                    break;
                }
            }
        }
        List<String> ids = new ArrayList<>();
        if (rows == null) {
            return ids;
        }
        for (JsonNode row : rows) {
            for (String key : List.of("uid", "id", "name")) {
                if (row.hasNonNull(key)) {
                    ids.add(row.get(key).asText());
                    break;
                }
            }
        }
        return ids;
    }

    private JsonNode readAs(MockHttpServletRequestBuilder request, String login) throws Exception {
        MockHttpServletResponse response = read(request, login);
        assertThat(response.getStatus()).as("the administrator's list").isEqualTo(200);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    private int statusAs(MockHttpServletRequestBuilder request, String login) throws Exception {
        return read(request, login).getStatus();
    }

    private MockHttpServletResponse read(MockHttpServletRequestBuilder request, String login) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + A2Tokens.token(jwtKey, login)))
            .andReturn().getResponse();
    }
}
