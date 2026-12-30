package org.nmcpye.datarun.web.rest.postgres.optionset;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.IntegrationTest;
import org.nmcpye.datarun.security.jwt.JwtAuthenticationTestUtils;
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
import static org.nmcpye.datarun.web.rest.postgres.optionset.OptionSetRoutes.JSON;
import static org.nmcpye.datarun.web.rest.postgres.optionset.OptionSetRoutes.find;
import static org.nmcpye.datarun.web.rest.postgres.optionset.OptionSetRoutes.without;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;

/**
 * {@code DELETE optionSets/{uid}}: a set no live form uses is deleted, and phones are no longer served it; a set a live
 * form uses, in any of its versions, is refused with 409 naming the forms, and nothing changes. A form is live while
 * its template is not deleted; phones read every version of their forms ({@code formTemplateVersions}) and every set
 * those versions name ({@code OptionSetFilter}). Each test saves sets, data elements and forms of its own, removed
 * after it. Ids, codes and names are invented.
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

    /**
     * A body's deletion state is ignored, so a save of a deleted set's copy, as the admin lists it (deleted, with its
     * time), makes it live again with the options it served: sending the set means live, as listing an option does.
     */
    @Test
    void aSaveOfADeletedSetsCopyMakesItLiveAgainWithItsOptions() throws Exception {
        create("osDelSav1");
        routes().save(without(routes().served("osDelSav1"), "TWO").toString());
        routes().delete("osDelSav1");
        JsonNode copy = find(routes().servedWithDeleted(), "osDelSav1");
        assertThat(copy.get("deleted").asBoolean()).as("listed deleted").isTrue();

        routes().save(copy.toString());

        assertThat(routes().setRowDeleted("osDelSav1")).isFalse();
        assertThat(routes().servedCodes("osDelSav1")).containsExactly("ONE", "THREE");
    }

    /**
     * A form whose field names the set. The form is published after an option of the set was removed: publishing a
     * form that names a set still passes.
     */
    @Test
    void aSetAFieldOfALiveFormNamesIsNotDeleted() throws Exception {
        create("osDelUse1");
        routes().save(without(routes().served("osDelUse1"), "TWO").toString());
        dataElement("osDeUse0001", "os_delete_use_choice", null);
        publish("osDelFrm01", "os delete form one", "osDeUse0001", "osDelUse1");

        MvcResult refused = routes().delete("osDelUse1");

        assertRefusedAndUnchanged(refused, "osDelUse1", "`osDelFrm01` (os delete form one)", "ONE", "THREE");
    }

    @Test
    void aSetTheDataElementOfALiveFormsFieldNamesIsNotDeleted() throws Exception {
        create("osDelDe01");
        dataElement("osDeDe00001", "os_delete_de_choice", "osDelDe01");
        publish("osDelFrm02", "os delete form two", "osDeDe00001", null);

        MvcResult refused = routes().delete("osDelDe01");

        assertRefusedAndUnchanged(refused, "osDelDe01", "`osDelFrm02` (os delete form two)", "ONE", "TWO", "THREE");
    }

    /** Phones keep reading an older version of a form, for the records made with it. */
    @Test
    void aSetOnlyAnOlderVersionOfALiveFormNamesIsNotDeleted() throws Exception {
        create("osDelOld1");
        dataElement("osDeOld0001", "os_delete_old_choice", null);
        publish("osDelFrm03", "os delete form three", "osDeOld0001", "osDelOld1");
        publish("osDelFrm03", "os delete form three", "osDeOld0001", null);

        MvcResult refused = routes().delete("osDelOld1");

        assertRefusedAndUnchanged(refused, "osDelOld1", "`osDelFrm03` (os delete form three)", "ONE", "TWO", "THREE");
    }

    @Test
    void theRefusalNamesEveryLiveFormThatUsesTheSet() throws Exception {
        create("osDelTwo1");
        dataElement("osDeTwo0001", "os_delete_two_choice", null);
        publish("osDelFrm05", "os delete form five", "osDeTwo0001", "osDelTwo1");
        publish("osDelFrm04", "os delete form four", "osDeTwo0001", "osDelTwo1");

        MvcResult refused = routes().delete("osDelTwo1");

        assertRefusedAndUnchanged(refused, "osDelTwo1",
            "`osDelFrm04` (os delete form four), `osDelFrm05` (os delete form five)", "ONE", "TWO", "THREE");
    }

    @Test
    void aSetOnlyADeletedFormNamesIsDeleted() throws Exception {
        create("osDelGon1");
        dataElement("osDeGon0001", "os_delete_gone_choice", null);
        publish("osDelFrm06", "os delete form six", "osDeGon0001", "osDelGon1");
        MvcResult formDeleted = mvc.perform(delete("/api/v1/dataFormTemplates/osDelFrm06")
                .header("Authorization", "Bearer " + JwtAuthenticationTestUtils.createValidTokenForUser(jwtKey, "admin")))
            .andReturn();
        assertThat(formDeleted.getResponse().getStatus()).as("the form deleted first").isEqualTo(204);

        MvcResult deleted = routes().delete("osDelGon1");

        assertThat(deleted.getResponse().getStatus()).as(deleted.getResponse().getContentAsString()).isEqualTo(204);
        assertThat(routes().setRowDeleted("osDelGon1")).isTrue();
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private void assertRefusedAndUnchanged(MvcResult refused, String set, String formsNamed, String... served)
        throws Exception {
        assertThat(refused.getResponse().getStatus()).as(refused.getResponse().getContentAsString()).isEqualTo(409);
        assertThat(JSON.readTree(refused.getResponse().getContentAsString()).get("detail").asText()).isEqualTo(
            "Option set `" + set + "` was not deleted: live forms use it in one of their versions, and phones read "
                + "every version: " + formsNamed + ". Delete those forms first, or keep the set.");
        assertThat(routes().setRowDeleted(set)).isFalse();
        assertThat(routes().servedCodes(set)).containsExactly(served);
    }

    /** Saves, through the API, the set {@code uid} with options ONE, TWO and THREE. */
    private void create(String uid) throws Exception {
        sets.add(uid);
        routes().save("""
            {"id": "os-%1$s", "uid": "%1$s", "code": "%1$s", "name": "os delete %1$s",
             "options": [{"code": "ONE", "name": "One"}, {"code": "TWO", "name": "Two"},
                         {"code": "THREE", "name": "Three"}]}""".formatted(uid));
    }

    /** A SelectOne data element, naming the set {@code optionSet} when one is given. */
    private void dataElement(String uid, String name, String optionSet) {
        dataElements.add(uid);
        routes().sql("""
            INSERT INTO data_element (id, uid, code, name, type, option_set_id, created_by)
            VALUES ('%1$s', '%1$s', '%1$s', '%2$s', 'SelectOne',
                    (SELECT id FROM option_set WHERE uid = %3$s), 'os-test')"""
            .formatted(uid, name, optionSet == null ? "NULL" : "'" + optionSet + "'"));
    }

    /** Publishes a version of the form, whose one field is the data element, naming {@code optionSet} if given. */
    private void publish(String form, String name, String dataElement, String optionSet) throws Exception {
        if (!forms.contains(form)) {
            forms.add(form);
        }
        MvcResult published = routes().publish("""
            {"uid": "%s", "name": "%s", "deleted": false,
             "fields": [{"id": "%s", "parent": "main", "type": "SelectOne"%s}],
             "sections": [{"name": "main"}]}"""
            .formatted(form, name, dataElement, optionSet == null ? "" : ", \"optionSet\": \"" + optionSet + "\""));
        assertThat(published.getResponse().getStatus()).as(published.getResponse().getContentAsString())
            .isEqualTo(200);
    }

    private OptionSetRoutes routes() {
        return new OptionSetRoutes(mvc, jdbc, transactionManager, entityManagerFactory, jwtKey);
    }
}
