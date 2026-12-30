package org.nmcpye.datarun.web.rest.postgres.optionset;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManagerFactory;
import org.nmcpye.datarun.security.jwt.JwtAuthenticationTestUtils;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The option-set routes as the admin and the phones call them, and the stored rows behind them, for the option-set
 * integration tests. Every call is the admin's.
 */
final class OptionSetRoutes {

    static final ObjectMapper JSON = new ObjectMapper();

    private final MockMvc mvc;
    private final NamedParameterJdbcTemplate jdbc;
    private final PlatformTransactionManager transactionManager;
    private final EntityManagerFactory entityManagerFactory;
    private final String jwtKey;

    OptionSetRoutes(MockMvc mvc, NamedParameterJdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                    EntityManagerFactory entityManagerFactory, String jwtKey) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.transactionManager = transactionManager;
        this.entityManagerFactory = entityManagerFactory;
        this.jwtKey = jwtKey;
    }

    // ------------------------------------------------------------------------------------------------- writes

    /** {@code POST optionSets}, the admin's save, new or existing. */
    MvcResult post(String body) throws Exception {
        return send(MockMvcRequestBuilders.post("/api/v1/optionSets"),
            body);
    }

    /** A {@code POST optionSets} that must answer 200. */
    void save(String body) throws Exception {
        MvcResult saved = post(body);
        assertThat(saved.getResponse().getStatus()).as(saved.getResponse().getContentAsString()).isEqualTo(200);
    }

    /** {@code PUT optionSets/{uid}}. */
    MvcResult put(String uid, String body) throws Exception {
        return send(MockMvcRequestBuilders.put("/api/v1/optionSets/" + uid),
            body);
    }

    /** {@code DELETE optionSets/{uid}}. */
    MvcResult delete(String uid) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.delete("/api/v1/optionSets/" + uid).header("Authorization", admin()))
            .andReturn();
    }

    /** {@code POST dataFormTemplates}: publishes a version of a form. */
    MvcResult publish(String body) throws Exception {
        return send(MockMvcRequestBuilders.post("/api/v1/dataFormTemplates"),
            body);
    }

    private MvcResult send(MockHttpServletRequestBuilder request, String body) throws Exception {
        return mvc.perform(request.header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON)
            .content(body)).andReturn();
    }

    // -------------------------------------------------------------------------------------------------- reads

    /** Every option set, as the phones read them: {@code GET optionSets?paged=false}. */
    JsonNode served() throws Exception {
        return list("/api/v1/optionSets?paged=false");
    }

    /** Every option set, deleted ones too: {@code GET optionSets?paged=false&includeDeleted=true}. */
    JsonNode servedWithDeleted() throws Exception {
        return list("/api/v1/optionSets?paged=false&includeDeleted=true");
    }

    private JsonNode list(String path) throws Exception {
        MvcResult read = mvc.perform(MockMvcRequestBuilders.get(path).header("Authorization", admin())).andReturn();
        assertThat(read.getResponse().getStatus()).as(read.getResponse().getContentAsString()).isEqualTo(200);
        return JSON.readTree(read.getResponse().getContentAsString()).get("optionSets");
    }

    /** The set as the phones' list serves it, which the admin copies to edit it. */
    ObjectNode served(String uid) throws Exception {
        JsonNode set = find(served(), uid);
        if (set == null) {
            throw new AssertionError("Option set " + uid + " is not served");
        }
        return (ObjectNode) set.deepCopy();
    }

    /** Whether the phones' list holds the set. */
    boolean isServed(String uid) throws Exception {
        return find(served(), uid) != null;
    }

    static JsonNode find(JsonNode sets, String uid) {
        for (JsonNode set : sets) {
            if (uid.equals(set.path("uid").asText())) {
                return set;
            }
        }
        return null;
    }

    /** The codes the set's served options hold, in their order; fails on an element that is not an option. */
    List<String> servedCodes(String uid) throws Exception {
        return codes(served(uid));
    }

    static List<String> codes(JsonNode set) {
        List<String> codes = new ArrayList<>();
        for (JsonNode option : set.get("options")) {
            assertThat(option.isObject()).as("every served element is an option: " + set.get("options")).isTrue();
            codes.add(option.get("code").asText());
        }
        return codes;
    }

    static ArrayNode options(ObjectNode set) {
        return (ArrayNode) set.get("options");
    }

    /** The set's copy without the option of this code. */
    static ObjectNode without(ObjectNode set, String code) {
        ArrayNode options = options(set);
        for (int i = 0; i < options.size(); i++) {
            if (code.equals(options.get(i).path("code").asText())) {
                options.remove(i);
                return set;
            }
        }
        throw new AssertionError("No option " + code + " in " + set);
    }

    // ------------------------------------------------------------------------------------------- stored rows

    /** The set's stored options, by code, as {@code code:live} or {@code code:removed}, ordered by code then id. */
    List<String> optionRows(String setUid) {
        return jdbc.queryForList("""
                SELECT ov.code || ':' || CASE WHEN ov.deleted_at IS NULL THEN 'live' ELSE 'removed' END
                FROM option_value ov JOIN option_set os ON os.id = ov.option_set_id
                WHERE os.uid = :uid ORDER BY ov.code, ov.id""",
            Map.of("uid", setUid), String.class);
    }

    /** Whether the set's own row is marked deleted. */
    boolean setRowDeleted(String setUid) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT deleted_at IS NOT NULL FROM option_set WHERE uid = :uid", Map.of("uid", setUid), Boolean.class));
    }

    /** One column of the stored option with this uid, as text. */
    String optionColumn(String optionUid, String column) {
        return jdbc.queryForObject("SELECT " + column + "::text FROM option_value WHERE uid = :uid",
            Map.of("uid", optionUid), String.class);
    }

    String optionId(String optionUid) {
        return jdbc.queryForObject("SELECT id FROM option_value WHERE uid = :uid", Map.of("uid", optionUid),
            String.class);
    }

    /** Runs SQL in a transaction of its own, then empties the entity cache, as a script or a hand-made fix would. */
    void sql(String statement) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> jdbc.update(statement, Map.of()));
        entityManagerFactory.getCache().evictAll();
    }

    /** Removes these sets and their options, and these forms with their versions and elements. */
    void remove(Collection<String> setUids, Collection<String> formUids) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            if (!formUids.isEmpty()) {
                Map<String, Object> forms = Map.of("forms", formUids);
                jdbc.update("DELETE FROM canonical_element WHERE template_uid IN (:forms)", forms);
                jdbc.update("DELETE FROM data_template_version WHERE template_uid IN (:forms)", forms);
                jdbc.update("DELETE FROM data_template WHERE uid IN (:forms)", forms);
            }
            if (!setUids.isEmpty()) {
                Map<String, Object> sets = Map.of("sets", setUids);
                jdbc.update("UPDATE data_element SET option_set_id = NULL WHERE option_set_id IN "
                    + "(SELECT id FROM option_set WHERE uid IN (:sets))", sets);
                jdbc.update("DELETE FROM option_value WHERE option_set_id IN "
                    + "(SELECT id FROM option_set WHERE uid IN (:sets))", sets);
                jdbc.update("DELETE FROM option_set WHERE uid IN (:sets)", sets);
            }
        });
        entityManagerFactory.getCache().evictAll();
    }

    private String admin() {
        return "Bearer " + JwtAuthenticationTestUtils.createValidTokenForUser(jwtKey, "admin");
    }
}
