package org.nmcpye.datarun.web.rest.v1.appsettings;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.nmcpye.datarun.IntegrationTest;
import org.nmcpye.datarun.web.v2.fixtures.V2TestUsers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.web.rest.v1.appsettings.AppSettingsContract.assertTheAppReadsAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * {@code GET /api/v1/appSettings} in the application's own chain: authenticated as every route of the sync, as app
 * 6.1.3 asks it (m@release/6.1.3 lib/core/settings/app_settings.dart:174-194: the session's bearer token, the app
 * version header), and answered with the app's own defaults while nothing is set.
 */
@IntegrationTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AppSettingsResourceIT {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private NamedParameterJdbcTemplate namedJdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Value("${jhipster.security.authentication.jwt.base64-secret}")
    private String jwtKey;

    @BeforeAll
    void accounts() {
        V2TestUsers.ensure(namedJdbc, transactionManager);
    }

    @Test
    void aSignedInPhoneReadsTheAppsOwnDefaults() throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/appSettings")
                .header(HttpHeaders.AUTHORIZATION, V2TestUsers.bearer(jwtKey, V2TestUsers.CALLER_A))
                .header("X-App-Version", "6.1.3+58"))
            .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        var body = JSON.readTree(result.getResponse().getContentAsString());
        assertTheAppReadsAll(body);
        assertThat(body).isEqualTo(JSON.readTree("""
            {"moveSplit": true, "startConfirmation": true, "home": "forms", "syncIntervalHours": 24,
             "share": true, "backgroundSync": true}"""));
    }

    @Test
    void withoutASessionItIsRefused() throws Exception {
        assertThat(mvc.perform(get("/api/v1/appSettings")).andReturn().getResponse().getStatus()).isEqualTo(401);
    }
}
