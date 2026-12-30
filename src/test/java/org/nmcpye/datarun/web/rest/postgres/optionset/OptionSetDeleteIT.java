package org.nmcpye.datarun.web.rest.postgres.optionset;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.web.rest.postgres.optionset.OptionSetRoutes.find;
import static org.nmcpye.datarun.web.rest.postgres.optionset.OptionSetRoutes.without;

/**
 * {@code DELETE optionSets/{uid}}: the set is deleted, its options as they were, and phones are no longer served it.
 * Each test saves sets of its own, removed after it. Ids, codes and names are invented.
 */
@IntegrationTest
@AutoConfigureMockMvc
class OptionSetDeleteIT {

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
    private final List<String> forms = new ArrayList<>();
    private final List<String> dataElements = new ArrayList<>();

    @AfterEach
    void removeWhatTheTestSaved() {
        routes().remove(sets, forms);
        for (String uid : dataElements) {
            routes().sql("DELETE FROM data_element WHERE uid = '" + uid + "'");
        }
    }

    @Test
    void aSetNoFormUsesIsDeletedAndNoLongerServed() throws Exception {
        create("osDelFre1");

        MvcResult deleted = routes().delete("osDelFre1");

        assertThat(deleted.getResponse().getStatus()).as(deleted.getResponse().getContentAsString()).isEqualTo(204);
        assertThat(routes().setRowDeleted("osDelFre1")).isTrue();
        assertThat(routes().isServed("osDelFre1")).isFalse();
    }

    /** The admin still lists a deleted set by asking for deleted ones. */
    @Test
    void aDeletedSetIsListedWhenTheRequestAsksForDeletedOnes() throws Exception {
        create("osDelLst1");
        routes().delete("osDelLst1");

        JsonNode listed = find(routes().servedWithDeleted(), "osDelLst1");

        assertThat(listed).isNotNull();
        assertThat(listed.get("deleted").asBoolean()).isTrue();
    }

    /** Deleting marks the set alone: its options keep their rows as they were, the one removed before included. */
    @Test
    void aDeletedSetsOptionsStayAsTheyWere() throws Exception {
        create("osDelKep1");
        routes().save(without(routes().served("osDelKep1"), "TWO").toString());

        MvcResult deleted = routes().delete("osDelKep1");

        assertThat(deleted.getResponse().getStatus()).as(deleted.getResponse().getContentAsString()).isEqualTo(204);
        assertThat(routes().optionRows("osDelKep1")).containsExactly("ONE:live", "THREE:live", "TWO:removed");
    }

    // ------------------------------------------------------------------------------------------------ helpers

    /** Saves, through the API, the set {@code uid} with options ONE, TWO and THREE. */
    private void create(String uid) throws Exception {
        sets.add(uid);
        routes().save("""
            {"id": "os-%1$s", "uid": "%1$s", "code": "%1$s", "name": "os delete %1$s",
             "options": [{"code": "ONE", "name": "One"}, {"code": "TWO", "name": "Two"},
                         {"code": "THREE", "name": "Three"}]}""".formatted(uid));
    }

    private OptionSetRoutes routes() {
        return new OptionSetRoutes(mvc, jdbc, transactionManager, entityManagerFactory, jwtKey);
    }
}
