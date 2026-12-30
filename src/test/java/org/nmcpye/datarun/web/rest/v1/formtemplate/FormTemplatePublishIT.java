package org.nmcpye.datarun.web.rest.v1.formtemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * A new form template published through the authoring route is live, and is listed on the phones' routes, whether or
 * not the request names {@code deleted}. Ids and names are invented.
 */
@IntegrationTest
@AutoConfigureMockMvc
class FormTemplatePublishIT {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Value("${jhipster.security.authentication.jwt.base64-secret}")
    private String jwtKey;

    @BeforeEach
    void dataElement() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> jdbc.update("""
                INSERT INTO data_element (id, uid, code, name, type, created_by)
                VALUES ('tp-de-note', 'tpDeNote001', 'tpDeNote001', 'tp publish note', 'Text', 'tp-test')
                ON CONFLICT DO NOTHING""", Map.of()));
    }

    @Test
    void aNewTemplatePublishedWithoutDeletedIsLiveAndListedForPhones() throws Exception {
        MvcResult published = publish("""
            {"uid": "tpFormNoDel", "name": "tp form without deleted",
             "fields": [{"id": "tpDeNote001", "parent": "main", "type": "Text"}],
             "sections": [{"name": "main"}]}""");

        assertThat(published.getResponse().getStatus()).as(published.getResponse().getContentAsString())
            .isEqualTo(200);
        assertThat(listed("/api/v1/formTemplates?paged=false", "formTemplates", "uid")).contains("tpFormNoDel");
        assertThat(listed("/api/v1/formTemplateVersions?paged=false", "formTemplateVersions", "templateUid"))
            .contains("tpFormNoDel");
        assertThat(jdbc.queryForObject("SELECT deleted::text FROM data_template WHERE uid = 'tpFormNoDel'",
            Map.of(), String.class)).isEqualTo("false");
    }

    private MvcResult publish(String body) throws Exception {
        return mvc.perform(post("/api/v1/dataFormTemplates")
                .header("Authorization", "Bearer " + JwtAuthenticationTestUtils.createValidTokenForUser(jwtKey, "admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andReturn();
    }

    /** The values of {@code property} of the items a list route answers, as the phones read it. */
    private List<String> listed(String route, String items, String property) throws Exception {
        MvcResult read = mvc.perform(get(route)
                .header("Authorization", "Bearer " + JwtAuthenticationTestUtils.createValidTokenForUser(jwtKey, "admin")))
            .andReturn();
        assertThat(read.getResponse().getStatus()).as(read.getResponse().getContentAsString()).isEqualTo(200);
        List<String> values = new ArrayList<>();
        for (JsonNode item : JSON.readTree(read.getResponse().getContentAsString()).get(items)) {
            values.add(item.path(property).asText());
        }
        return values;
    }
}
