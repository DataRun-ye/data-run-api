package org.nmcpye.datarun.web.filter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.nmcpye.datarun.IntegrationTest;
import org.nmcpye.datarun.clientrouteuse.ClientRouteUseService;
import org.nmcpye.datarun.web.v2.fixtures.V2TestUsers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.HandlerMapping;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The filter in the application's own chain: after the security chain, so it knows the account, whichever credential
 * the client used, and around MVC, so it records the route pattern MVC matched with the handler method it called, or a
 * prefix marked as no route.
 */
@IntegrationTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LastSeenFilterIT {

    private static final String DART = "Dart/3.5 (dart:io)";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ClientRouteUseService clientRouteUse;

    @Autowired
    private JdbcTemplate jdbc;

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

    /** Requests other tests made are flushed, then every row goes, so that only this test's requests remain. */
    @BeforeEach
    void startFromAnEmptyRecord() {
        emptyTheRecord();
    }

    @AfterEach
    void emptyTheRecord() {
        clientRouteUse.flush();
        // The pool does not auto-commit: outside a transaction the delete would be rolled back.
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
            jdbc.update("DELETE FROM telemetry.client_route_use"));
    }

    private static String adminTool() {
        return "Basic " + Base64.getEncoder().encodeToString("admin:admin".getBytes(StandardCharsets.UTF_8));
    }

    private String adminId() {
        return jdbc.queryForObject("SELECT id FROM app_user WHERE login = 'admin'", String.class);
    }

    private List<String> rows() {
        return jdbc.query("""
                SELECT user_id, route_family, user_agent, app_version, request_count
                FROM telemetry.client_route_use ORDER BY user_id, route_family, user_agent""",
            (rs, n) -> String.join(" | ", rs.getString("user_id"), rs.getString("route_family"),
                rs.getString("user_agent"), String.valueOf(rs.getString("app_version")),
                String.valueOf(rs.getLong("request_count"))));
    }

    @Test
    void recordsEachAccountsRoutePatternsWithItsClientSignatureAndAppVersion() throws Exception {
        String phone = V2TestUsers.bearer(jwtKey, V2TestUsers.CALLER_A);
        String adminTool = adminTool();

        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/api/v1/myDetails").header(HttpHeaders.AUTHORIZATION, phone)
                .header(HttpHeaders.USER_AGENT, DART).header("X-App-Version", "6.1.2+60"));
        }
        MvcResult removed = mvc.perform(get("/api/v1/removedRoute/aBcDeFgHiJ1/rows")
            .header(HttpHeaders.AUTHORIZATION, phone).header(HttpHeaders.USER_AGENT, DART)).andReturn();
        assertThat(removed.getResponse().getStatus()).isEqualTo(404);
        assertThat(removed.getRequest().getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE))
            .as("MVC falls back to the static resources' catch-all").isEqualTo("/**");
        mvc.perform(get("/api/v1/myDetails").header(HttpHeaders.AUTHORIZATION, adminTool));
        mvc.perform(get("/api/v1/authenticate"));
        clientRouteUse.flush();

        assertThat(rows()).as("the sign-in status request, without an account, is not recorded")
            .containsExactlyInAnyOrder(
                V2TestUsers.CALLER_A_ID + " | GET /api/v1/myDetails #getMyDetails | " + DART + " | 6.1.2+60 | 2",
                V2TestUsers.CALLER_A_ID + " | GET /api/v1/removedRoute (no route matched) | " + DART + " | null | 1",
                adminId() + " | GET /api/v1/myDetails #getMyDetails |  | null | 1");
    }

    /**
     * The legacy upload and the upload with referenceVersion=1 share their path and differ by handler, so they are two
     * rows. The admin's account passes the uploads' access check, and an empty upload stores nothing.
     */
    @Test
    void theLegacyAndTheVersionedUploadAreTwoRouteFamilies() throws Exception {
        for (String path : List.of("/api/v1/dataSubmission/bulk", "/api/v1/dataSubmission/bulk?referenceVersion=1")) {
            assertThat(mvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, adminTool())
                    .header(HttpHeaders.USER_AGENT, DART).contentType(MediaType.APPLICATION_JSON).content("[]"))
                .andReturn().getResponse().getStatus()).as(path).isEqualTo(200);
        }
        clientRouteUse.flush();

        assertThat(rows()).containsExactlyInAnyOrder(
            adminId() + " | POST /api/v1/dataSubmission/bulk #saveAll | " + DART + " | null | 1",
            adminId() + " | POST /api/v1/dataSubmission/bulk #saveVersionedUpload | " + DART + " | null | 1");
    }
}
