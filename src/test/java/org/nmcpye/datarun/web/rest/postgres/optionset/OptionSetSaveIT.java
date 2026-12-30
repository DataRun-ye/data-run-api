package org.nmcpye.datarun.web.rest.postgres.optionset;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.nmcpye.datarun.IntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.nmcpye.datarun.web.rest.postgres.optionset.OptionSetRoutes.JSON;
import static org.nmcpye.datarun.web.rest.postgres.optionset.OptionSetRoutes.codes;
import static org.nmcpye.datarun.web.rest.postgres.optionset.OptionSetRoutes.options;
import static org.nmcpye.datarun.web.rest.postgres.optionset.OptionSetRoutes.without;

/**
 * An admin's saves of an option set, through {@code POST optionSets} and {@code PUT optionSets/{uid}}, as the phones
 * then read the set ({@code GET optionSets?paged=false}) and as its rows are stored. Each test saves sets of its own,
 * removed after it. Ids, codes and names are invented.
 */
@IntegrationTest
@AutoConfigureMockMvc
class OptionSetSaveIT {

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

    private final List<String> sets = new ArrayList<>();

    @AfterEach
    void removeSets() {
        routes().remove(sets, List.of());
    }

    // ------------------------------------------------------------------------------------------------ removal

    @ParameterizedTest(name = "removing {0}")
    @CsvSource({"ONE, osRemONE1, TWO THREE", "TWO, osRemTWO1, ONE THREE", "THREE, osRemTHR1, ONE TWO"})
    void anOptionLeftOutIsNoLongerServedAndTheOnesKeptAreServedInOrder(String removed, String set, String kept)
        throws Exception {
        create(set);

        routes().save(without(routes().served(set), removed).toString());

        assertThat(routes().servedCodes(set)).containsExactly(kept.split(" "));
    }

    @Test
    void theAdminsNextSaveOfTheSetFromItsServedCopyKeepsTheRemoval() throws Exception {
        create("osRoundT1");
        routes().save(without(routes().served("osRoundT1"), "ONE").toString());

        ObjectNode copy = routes().served("osRoundT1");
        copy.put("name", "os save osRoundT1 renamed");
        routes().save(copy.toString());

        assertThat(routes().servedCodes("osRoundT1")).containsExactly("TWO", "THREE");
        assertThat(routes().optionRows("osRoundT1")).containsExactly("ONE:removed", "THREE:live", "TWO:live");
    }

    @Test
    void aRemovedOptionsCodeCanBeListedAgainAsANewOption() throws Exception {
        create("osReAdd01");
        routes().save(without(routes().served("osReAdd01"), "ONE").toString());

        ObjectNode copy = routes().served("osReAdd01");
        options(copy).addObject().put("code", "ONE").put("name", "One again");
        MvcResult saved = routes().post(copy.toString());

        assertThat(saved.getResponse().getStatus()).as(saved.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(routes().servedCodes("osReAdd01")).containsExactly("TWO", "THREE", "ONE");
    }

    @Test
    void aNewOptionCanTakeTheCodeOfALiveOneTheSameSaveLeavesOut() throws Exception {
        create("osReplac1");

        ObjectNode copy = without(routes().served("osReplac1"), "ONE");
        options(copy).insertObject(0).put("code", "ONE").put("name", "One");
        routes().save(copy.toString());

        assertThat(routes().servedCodes("osReplac1")).containsExactly("ONE", "TWO", "THREE");
        assertThat(routes().optionRows("osReplac1"))
            .containsExactlyInAnyOrder("ONE:removed", "ONE:live", "THREE:live", "TWO:live");
    }

    @Test
    void listingARemovedOptionByItsIdRestoresIt() throws Exception {
        create("osRelist1");
        routes().save(without(routes().served("osRelist1"), "THREE").toString());
        assertThat(routes().servedCodes("osRelist1")).as("removed first").containsExactly("ONE", "TWO");

        ObjectNode copy = routes().served("osRelist1");
        options(copy).addObject().put("id", routes().optionId("osRelist1o3")).put("uid", "osRelist1o3")
            .put("code", "THREE").put("name", "Three");
        routes().save(copy.toString());

        assertThat(routes().servedCodes("osRelist1")).containsExactly("ONE", "TWO", "THREE");
        assertThat(routes().optionRows("osRelist1")).containsExactly("ONE:live", "THREE:live", "TWO:live");
    }

    // ---------------------------------------------------------------------------------------- deletion state

    static Stream<Arguments> deletionMembers() {
        return Stream.of(
            arguments("the set", "deleted", "true"),
            arguments("the set", "deletedAt", "\"2026-12-01T00:00:00Z\""),
            arguments("an option", "deleted", "true"),
            arguments("an option", "deletedAt", "\"2026-12-01T00:00:00Z\""));
    }

    /** Deletion is the routes' to change, never a member's: listing an option means live. */
    @ParameterizedTest(name = "{1} on {0}")
    @MethodSource("deletionMembers")
    void aDeletionStateSentInTheBodyIsIgnored(String on, String member, String value) throws Exception {
        String set = "osFlag" + ("the set".equals(on) ? "S" : "O") + ("deleted".equals(member) ? "D" : "A") + "1";
        create(set);

        ObjectNode copy = routes().served(set);
        ObjectNode target = "the set".equals(on) ? copy : (ObjectNode) options(copy).get(0);
        target.set(member, JSON.readTree(value));
        routes().save(copy.toString());

        assertThat(routes().setRowDeleted(set)).isFalse();
        assertThat(routes().optionRows(set)).containsExactly("ONE:live", "THREE:live", "TWO:live");
        assertThat(routes().servedCodes(set)).containsExactly("ONE", "TWO", "THREE");
    }

    // --------------------------------------------------------------------------- description and properties

    @Test
    void anOptionsDescriptionAndPropertiesAreKeptByASaveThatDoesNotNameThem() throws Exception {
        create("osDescKp1");

        ObjectNode copy = routes().served("osDescKp1");
        ((ObjectNode) options(copy).get(0)).put("name", "One renamed");
        routes().save(copy.toString());

        assertThat(routes().optionColumn("osDescKp1o1", "name")).isEqualTo("One renamed");
        assertThat(routes().optionColumn("osDescKp1o1", "description")).isEqualTo("the first");
        assertThat(routes().optionColumn("osDescKp1o1", "properties_map")).isEqualTo("{\"colour\": \"red\"}");
        assertThat(routes().optionColumn("osDescKp1o2", "description")).isEqualTo("the second");
    }

    @Test
    void aDescriptionAndPropertiesTheSaveNamesAreWrittenAsSent() throws Exception {
        create("osDescNm1");

        ObjectNode copy = routes().served("osDescNm1");
        ((ObjectNode) options(copy).get(0)).put("description", "new words").putNull("properties");
        routes().save(copy.toString());

        assertThat(routes().optionColumn("osDescNm1o1", "description")).isEqualTo("new words");
        assertThat(routes().optionColumn("osDescNm1o1", "properties_map")).isNull();
    }

    // ---------------------------------------------------------------------------------------------- refusals

    static Stream<Arguments> refusedLists() {
        return Stream.of(
            arguments("the same code twice", "osDupCod1", (UnaryOperator<ObjectNode>) copy -> {
                options(copy).addObject().put("code", "TWO").put("name", "Second two");
                return copy;
            }, "options 2 and 4 both hold code `TWO`"),
            arguments("the same option twice", "osDupOpt1", (UnaryOperator<ObjectNode>) copy -> {
                options(copy).add(options(copy).get(0).deepCopy());
                return copy;
            }, "options 1 and 4 are the same option `osDupOpt1o1`"),
            arguments("a stored option's code changed", "osCodeCh1", (UnaryOperator<ObjectNode>) copy -> {
                ((ObjectNode) options(copy).get(0)).put("code", "UNO");
                return copy;
            }, "option 1 is option `osCodeCh1o1`, whose code is `ONE`: a code never changes, so list a new option "
                + "for `UNO`"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusedLists")
    void aListTheStoreCannotHoldAsSentIsRefusedWith400AndNothingChanges(String what, String set,
                                                                       UnaryOperator<ObjectNode> edit,
                                                                       String problem) throws Exception {
        create(set);

        MvcResult refused = routes().post(edit.apply(routes().served(set)).toString());

        assertThat(refused.getResponse().getStatus()).as(refused.getResponse().getContentAsString()).isEqualTo(400);
        JsonNode error = JSON.readTree(refused.getResponse().getContentAsString()).get("error");
        assertThat(error.get("error_code").asText()).isEqualTo("E1126");
        assertThat(error.get("message").asText()).isEqualTo("Option set `" + set + "` was not saved: " + problem);
        assertThat(routes().optionRows(set)).containsExactly("ONE:live", "THREE:live", "TWO:live");
        assertThat(routes().servedCodes(set)).containsExactly("ONE", "TWO", "THREE");
    }

    /** Through 6.6.0 the save wrote the request onto the other set's option and answered 200. */
    @Test
    void aSaveNamingAnOptionOfAnotherSetIsRefusedAndThatOptionStaysAsItWas() throws Exception {
        create("osForeig1");
        create("osForeig2");

        ObjectNode copy = routes().served("osForeig1");
        options(copy).addObject().put("id", routes().optionId("osForeig2o1")).put("uid", "osForeig2o1")
            .put("code", "FAR").put("name", "Taken");
        MvcResult refused = routes().post(copy.toString());

        assertThat(refused.getResponse().getStatus()).as(refused.getResponse().getContentAsString()).isEqualTo(400);
        assertThat(JSON.readTree(refused.getResponse().getContentAsString()).at("/error/message").asText())
            .isEqualTo("Option set `osForeig1` was not saved: option 4 names option `osForeig2o1` of another option set");
        assertThat(routes().optionColumn("osForeig2o1", "name")).isEqualTo("One");
        assertThat(routes().servedCodes("osForeig1")).containsExactly("ONE", "TWO", "THREE");
    }

    // --------------------------------------------------------------------------------------------- PUT route

    /** {@code PUT optionSets/{uid}} saves as {@code POST} does, and answers the set as stored. */
    @Test
    void thePutRouteRemovesTheOptionLeftOutKeepsDescriptionsAndAnswersTheSetAsServed() throws Exception {
        create("osPutRte1");

        MvcResult put = routes().put("osPutRte1", without(routes().served("osPutRte1"), "TWO").toString());

        assertThat(put.getResponse().getStatus()).as(put.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode answered = JSON.readTree(put.getResponse().getContentAsString());
        ObjectNode served = routes().served("osPutRte1");
        assertThat(codes(answered)).containsExactly("ONE", "THREE");
        assertThat(codes(served)).containsExactly("ONE", "THREE");
        assertThat(created(answered)).isEqualTo(created(served));
        assertThat(answered.get("options")).extracting(OptionSetSaveIT::created)
            .containsExactly("%s".formatted(created(options(served).get(0))), created(options(served).get(1)));
        assertThat(routes().optionColumn("osPutRte1o1", "description")).isEqualTo("the first");
    }

    // ------------------------------------------------------------------------------------------------ creation

    /**
     * A body's creation fields are ignored, so a save writes none: the set and each option it keeps answer, after
     * it, who created them and when, as before it.
     */
    @Test
    void aSaveKeepsWhoCreatedTheSetAndItsOptionsAndWhen() throws Exception {
        create("osCreatd1");
        routes().sql("UPDATE option_set SET created_by = 'os-maker', created_date = '2026-12-01T08:00:00Z' "
            + "WHERE uid = 'osCreatd1'");
        routes().sql("UPDATE option_value SET created_by = 'os-maker', created_date = '2026-12-01T08:00:00Z' "
            + "WHERE uid LIKE 'osCreatd1o_'");

        routes().save(without(routes().served("osCreatd1"), "TWO").toString());

        ObjectNode served = routes().served("osCreatd1");
        assertThat(created(served)).isEqualTo("os-maker 2026-12-01T08:00:00Z");
        assertThat(options(served)).extracting(OptionSetSaveIT::created)
            .containsExactly("os-maker 2026-12-01T08:00:00Z", "os-maker 2026-12-01T08:00:00Z");
    }

    private static String created(JsonNode member) {
        return member.path("createdBy").asText() + " " + member.path("createdDate").asText();
    }

    // ------------------------------------------------------------------------------------------- the contract

    /**
     * A set whose options are all live, at positions 1 to n, is served member for member as before this change (the
     * answer of 6.6.0, read on its code): the set's members, and each option's, with no description, properties,
     * position or deletion state of an option.
     */
    @Test
    void aSetOfLiveOptionsAtPositionsOneToNIsServedAsBefore() throws Exception {
        sets.add("osContrc1");
        routes().sql("""
            INSERT INTO option_set (id, uid, code, name, created_by, created_date, last_modified_by,
                                    last_modified_date, properties_map)
            VALUES ('os-contract', 'osContrc1', 'osContrc1', 'os contract', 'os-test', '2026-12-01T08:00:00Z',
                    'os-test', '2026-12-02T08:00:00Z', '{"group": "g"}')""");
        routes().sql("""
            INSERT INTO option_value (id, uid, code, name, description, option_set_id, sort_order, properties_map,
                                      translations, created_by, created_date, last_modified_by, last_modified_date)
            VALUES ('os-contract-1', 'osContrco1', 'YES', 'Yes', 'said yes', 'os-contract', 1, '{"k": "v"}',
                    '[{"locale": "ar", "property": "name", "value": "نعم"}]', 'os-test', '2026-12-01T08:00:00Z',
                    'os-test', '2026-12-02T08:00:00Z'),
                   ('os-contract-2', 'osContrco2', 'NO', 'No', NULL, 'os-contract', 2, NULL, NULL, 'os-test',
                    '2026-12-01T08:00:00Z', 'os-test', '2026-12-02T08:00:00Z')""");

        JsonNode served = routes().served("osContrc1");

        assertThat(served).isEqualTo(JSON.readTree(SERVED_CONTRACT_SET));
    }

    /** Measured on 6.6.0's code (develop at ae810e8f) with the rows above. */
    private static final String SERVED_CONTRACT_SET = """
        {"id": "os-contract", "uid": "osContrc1", "code": "osContrc1", "name": "os contract",
         "displayName": "os contract", "translations": [], "properties": {"group": "g"}, "deleted": false,
         "createdBy": "os-test", "createdDate": "2026-12-01T08:00:00Z",
         "lastModifiedBy": "os-test", "lastModifiedDate": "2026-12-02T08:00:00Z",
         "options": [
           {"id": "os-contract-1", "uid": "osContrco1", "code": "YES", "name": "Yes", "displayName": "Yes",
            "translations": [{"locale": "ar", "property": "name", "value": "نعم"}],
            "label": {"en": "Yes", "ar": "نعم"},
            "createdBy": "os-test", "createdDate": "2026-12-01T08:00:00Z",
            "lastModifiedBy": "os-test", "lastModifiedDate": "2026-12-02T08:00:00Z"},
           {"id": "os-contract-2", "uid": "osContrco2", "code": "NO", "name": "No", "displayName": "No",
            "translations": [],
            "createdBy": "os-test", "createdDate": "2026-12-01T08:00:00Z",
            "lastModifiedBy": "os-test", "lastModifiedDate": "2026-12-02T08:00:00Z"}]}""";

    // ----------------------------------------------------------------------------------------------- fixture

    /**
     * Saves, through the API, the set {@code uid} with options ONE, TWO and THREE, whose uids are the set's uid and
     * o1, o2, o3. ONE has a description and properties, TWO a description.
     */
    private void create(String uid) throws Exception {
        sets.add(uid);
        routes().save("""
            {"id": "os-%1$s", "uid": "%1$s", "code": "%1$s", "name": "os save %1$s",
             "options": [{"uid": "%1$so1", "code": "ONE", "name": "One", "description": "the first",
                          "properties": {"colour": "red"}},
                         {"uid": "%1$so2", "code": "TWO", "name": "Two", "description": "the second"},
                         {"uid": "%1$so3", "code": "THREE", "name": "Three"}]}""".formatted(uid));
    }

    private OptionSetRoutes routes() {
        return new OptionSetRoutes(mvc, jdbc, transactionManager, entityManagerFactory, jwtKey);
    }
}
