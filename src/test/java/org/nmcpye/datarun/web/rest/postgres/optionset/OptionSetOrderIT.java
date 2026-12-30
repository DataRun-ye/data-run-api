package org.nmcpye.datarun.web.rest.postgres.optionset;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.nmcpye.datarun.IntegrationTest;
import org.nmcpye.datarun.security.jwt.JwtAuthenticationTestUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * An option set's options, as the phones read them ({@code GET optionSets?paged=false}): in the order an admin saved
 * them, and every one of them, whatever positions the stored rows hold. Ids and names are invented.
 */
@IntegrationTest
@AutoConfigureMockMvc
class OptionSetOrderIT {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Value("${jhipster.security.authentication.jwt.base64-secret}")
    private String jwtKey;

    /** Every set written here, by SQL or through the API, goes, so that no other test reads its rows. */
    @AfterEach
    void removeSets() {
        routes().remove(List.of("osOrderOdd1", "osOrderTwc1", "osOrderSav1", "osOrderDel1", "osPosNone0",
            "osPosZero0", "osPosTwic0", "osPosGap00"), List.of());
    }

    /** Rows written outside the API (a script, a hand-made fix) can hold any position: 0, none, or one taken twice. */
    @Test
    void aSetWhoseRowsHoldPositionsZeroNoneOrTakenTwiceIsReadWithEveryOption() throws Exception {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.update("""
                INSERT INTO option_set (id, uid, code, name, created_by)
                VALUES ('os-order-odd', 'osOrderOdd1', 'osOrderOdd1', 'os order odd positions', 'os-test'),
                       ('os-order-twice', 'osOrderTwc1', 'osOrderTwc1', 'os order position twice', 'os-test')""",
                Map.of());
            jdbc.update("""
                INSERT INTO option_value (id, uid, code, name, option_set_id, sort_order, created_by)
                VALUES ('ov-odd-none', 'ovOddNone01', 'NONE', 'No position', 'os-order-odd', NULL, 'os-test'),
                       ('ov-odd-one', 'ovOddOne001', 'ONE', 'Position one', 'os-order-odd', 1, 'os-test'),
                       ('ov-odd-zero', 'ovOddZero01', 'ZERO', 'Position zero', 'os-order-odd', 0, 'os-test'),
                       ('ov-twice-a', 'ovTwiceA001', 'FIRST', 'First at two', 'os-order-twice', 2, 'os-test'),
                       ('ov-twice-b', 'ovTwiceB001', 'SECOND', 'Second at two', 'os-order-twice', 2, 'os-test'),
                       ('ov-twice-c', 'ovTwiceC001', 'START', 'At one', 'os-order-twice', 1, 'os-test')""",
                Map.of());
        });

        JsonNode sets = optionSets();

        assertThat(codes(set(sets, "osOrderOdd1"))).containsExactly("ZERO", "ONE", "NONE");
        assertThat(codes(set(sets, "osOrderTwc1"))).containsExactly("START", "FIRST", "SECOND");
    }

    /** The order is the list's, as the admin sends it; a position the request gives an option counts for nothing. */
    @Test
    void optionsAreReadInTheOrderTheAdminSavedThem() throws Exception {
        save("""
            {"id": "01OSORDERSAV00000000000001", "uid": "osOrderSav1", "code": "osOrderSav1", "name": "os order saved",
             "options": [{"uid": "ovSavRed001", "code": "RED", "name": "Red", "sortOrder": 0},
                         {"uid": "ovSavGreen1", "code": "GREEN", "name": "Green", "sortOrder": 0},
                         {"uid": "ovSavBlue01", "code": "BLUE", "name": "Blue"}]}""");
        assertThat(codes(set(optionSets(), "osOrderSav1"))).containsExactly("RED", "GREEN", "BLUE");

        ObjectNode reordered = (ObjectNode) set(optionSets(), "osOrderSav1").deepCopy();
        ArrayNode options = (ArrayNode) reordered.get("options");
        JsonNode red = options.remove(0);
        options.add(red);
        save(reordered.toString());

        assertThat(codes(set(optionSets(), "osOrderSav1"))).containsExactly("GREEN", "BLUE", "RED");
    }

    /**
     * An option the admin leaves out of a save is deleted: it keeps its row and its position, which an option kept
     * now holds too. Every option kept is still read, in the order saved; none takes another's place.
     */
    @Test
    void everyOptionKeptIsReadInOrderAfterAnotherIsLeftOut() throws Exception {
        save("""
            {"id": "01OSORDERDEL00000000000001", "uid": "osOrderDel1", "code": "osOrderDel1", "name": "os order deleted",
             "options": [{"uid": "ovDelOne001", "code": "ONE", "name": "One"},
                         {"uid": "ovDelTwo001", "code": "TWO", "name": "Two"},
                         {"uid": "ovDelThree1", "code": "THREE", "name": "Three"}]}""");
        ObjectNode withoutOne = (ObjectNode) set(optionSets(), "osOrderDel1").deepCopy();
        ((ArrayNode) withoutOne.get("options")).remove(0);
        save(withoutOne.toString());

        assertThat(codes(set(optionSets(), "osOrderDel1"))).containsExactly("TWO", "THREE");
    }

    /**
     * Rows of each kind a set can hold, beside a removed option: a position of none, 0, one taken twice, or a gap.
     * The phones' route answers with exactly the live options, by position then by id, and never an element that is
     * not an option. The removed option holds a position a live one holds too.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("positions")
    void aSetIsServedWithExactlyItsLiveOptionsWhateverPositionsItsRowsHold(String rows, String setUid,
                                                                          List<Row> stored, List<String> served)
        throws Exception {
        routes().sql("""
            INSERT INTO option_set (id, uid, code, name, created_by)
            VALUES ('%1$s', '%1$s', '%1$s', 'os positions %1$s', 'os-test')""".formatted(setUid));
        routes().sql("""
            INSERT INTO option_value (id, uid, code, name, option_set_id, sort_order, deleted_at, created_by)
            VALUES """ + String.join(", ", stored.stream().map(row -> row.sql(setUid)).toList()));

        assertThat(routes().servedCodes(setUid)).containsExactlyElementsOf(served);
    }

    static Stream<Arguments> positions() {
        return Stream.of(
            arguments("a position of none", "osPosNone0",
                List.of(live("a", "A", 1), live("b", "NONE", null), live("c", "C", 2), removed("d", "GONE", 2)),
                List.of("A", "C", "NONE")),
            arguments("a position of 0", "osPosZero0",
                List.of(live("a", "A", 1), live("b", "ZERO", 0), live("c", "C", 2), removed("d", "GONE", 0)),
                List.of("ZERO", "A", "C")),
            arguments("a position taken twice", "osPosTwic0",
                List.of(live("a", "A", 1), live("b", "B", 2), live("c", "C", 2), removed("d", "GONE", 1)),
                List.of("A", "B", "C")),
            arguments("a gap", "osPosGap00",
                List.of(live("a", "A", 1), live("b", "B", 5), live("c", "C", 9), removed("d", "GONE", 3)),
                List.of("A", "B", "C")));
    }

    /** A stored option row of the set: its id and uid are the set's uid and {@code suffix}, so ids sort by it. */
    record Row(String suffix, String code, Integer position, boolean removed) {
        String sql(String setUid) {
            return "('%1$s-%2$s', '%1$s%2$s', '%3$s', '%3$s name', '%1$s', %4$s, %5$s, 'os-test')"
                .formatted(setUid, suffix, code, position == null ? "NULL" : position, removed ? "now()" : "NULL");
        }
    }

    private static Row live(String suffix, String code, Integer position) {
        return new Row(suffix, code, position, false);
    }

    private static Row removed(String suffix, String code, Integer position) {
        return new Row(suffix, code, position, true);
    }

    private OptionSetRoutes routes() {
        return new OptionSetRoutes(mvc, jdbc, transactionManager, entityManagerFactory, jwtKey);
    }

    private void save(String body) throws Exception {
        MvcResult saved = mvc.perform(post("/api/v1/optionSets")
                .header("Authorization", "Bearer " + JwtAuthenticationTestUtils.createValidTokenForUser(jwtKey, "admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andReturn();
        assertThat(saved.getResponse().getStatus()).as(saved.getResponse().getContentAsString()).isEqualTo(200);
    }

    /** Every option set, as the phones read them. */
    private JsonNode optionSets() throws Exception {
        MvcResult read = mvc.perform(get("/api/v1/optionSets?paged=false")
                .header("Authorization", "Bearer " + JwtAuthenticationTestUtils.createValidTokenForUser(jwtKey, "admin")))
            .andReturn();
        assertThat(read.getResponse().getStatus()).as(read.getResponse().getContentAsString()).isEqualTo(200);
        return JSON.readTree(read.getResponse().getContentAsString()).get("optionSets");
    }

    private static JsonNode set(JsonNode sets, String uid) {
        for (JsonNode set : sets) {
            if (uid.equals(set.path("uid").asText())) {
                return set;
            }
        }
        throw new AssertionError("No option set " + uid);
    }

    private static List<String> codes(JsonNode set) {
        List<String> codes = new ArrayList<>();
        for (JsonNode option : set.get("options")) {
            codes.add(option.get("code").asText());
        }
        return codes;
    }
}
