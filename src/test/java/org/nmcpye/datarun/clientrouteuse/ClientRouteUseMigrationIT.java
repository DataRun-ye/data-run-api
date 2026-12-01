package org.nmcpye.datarun.clientrouteuse;

import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.Scope;
import liquibase.changelog.ChangeLogHistoryServiceFactory;
import liquibase.changelog.FastCheckService;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The client route use changeset on its own, against PostgreSQL: it adds schema telemetry, outside the analytics copy,
 * and one table keyed by user id, route family and user agent, with no column for a login, a name or a raw path; it
 * runs once, rolls back by dropping the table and the schema, and refuses to drop a schema someone else used.
 *
 * <p>Each test runs Liquibase, whose first run in a JVM can pass the default 15 seconds on a loaded machine, so each
 * has a minute.</p>
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ClientRouteUseMigrationIT {

    private static final String CHANGELOG =
        "config/liquibase/changelog/app-user-constraints/20261127-add-client-route-use.xml";
    private static final String CHANGESET = "20261127-01-client-route-use";

    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16.2");

    private static JdbcTemplate db;

    @BeforeAll
    static void startDatabase() {
        PG.start();
        db = new JdbcTemplate(new DriverManagerDataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword()));
    }

    @AfterAll
    static void stopDatabase() {
        PG.stop();
    }

    @BeforeEach
    void startFromNothing() {
        db.execute("DROP SCHEMA IF EXISTS telemetry CASCADE");
        db.execute("DROP TABLE IF EXISTS databasechangelog");
        db.execute("DROP TABLE IF EXISTS databasechangeloglock");
    }

    /** One Liquibase run, as a fresh process would make it. */
    private static void liquibase(boolean rollback) throws Exception {
        ChangeLogHistoryServiceFactory.getInstance().resetAll();
        Scope.getCurrentScope().getSingleton(FastCheckService.class).clearCache();
        try (Connection connection = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())) {
            Database database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            Liquibase liquibase = new Liquibase(CHANGELOG, new ClassLoaderResourceAccessor(), database);
            if (rollback) {
                liquibase.rollback(1, (String) null);
            } else {
                liquibase.update(new Contexts(), new LabelExpression());
            }
        }
    }

    private static boolean tableExists() {
        return Boolean.TRUE.equals(db.queryForObject(
            "SELECT to_regclass('telemetry.client_route_use') IS NOT NULL", Boolean.class));
    }

    private static boolean schemaExists() {
        return Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM pg_namespace WHERE nspname = 'telemetry')", Boolean.class));
    }

    private static List<String> runs() {
        return db.queryForList("SELECT exectype FROM databasechangelog WHERE id = ?", String.class, CHANGESET);
    }

    @Test
    void itAddsOneTableKeyedByUserRouteFamilyAndUserAgentOnceAndRollsBack() throws Exception {
        liquibase(false);

        List<Map<String, Object>> columns = db.queryForList("""
            SELECT column_name, data_type, character_maximum_length, is_nullable
            FROM information_schema.columns
            WHERE table_schema = 'telemetry' AND table_name = 'client_route_use'
            ORDER BY ordinal_position""");
        assertThat(columns).extracting(column -> column.get("column_name") + " " + column.get("data_type") + " "
                + column.get("character_maximum_length") + " " + column.get("is_nullable"))
            .containsExactly(
                "user_id character varying 26 NO",
                "route_family character varying 256 NO",
                "user_agent character varying 256 NO",
                "app_version character varying 32 YES",
                "first_seen timestamp with time zone null NO",
                "last_seen timestamp with time zone null NO",
                "request_count bigint null NO");
        assertThat(db.queryForObject("""
            SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'pk_client_route_use'""",
            String.class)).isEqualTo("PRIMARY KEY (user_id, route_family, user_agent)");
        assertThat(db.queryForObject("SELECT obj_description('telemetry'::regnamespace, 'pg_namespace')",
            String.class)).contains("DataRun publishes data only through schema feed");
        assertThat(db.queryForObject("SELECT obj_description('telemetry.client_route_use'::regclass)", String.class))
            .contains("Telemetry");
        assertThat(db.queryForObject("SELECT col_description('telemetry.client_route_use'::regclass, 2)",
            String.class)).as("route_family's comment").contains("the handler method's name");
        assertThat(db.queryForObject("SELECT to_regclass('public.client_route_use') IS NULL", Boolean.class))
            .as("nothing in public").isTrue();

        liquibase(false);
        assertThat(runs()).as("a second update runs nothing").containsExactly("EXECUTED");

        liquibase(true);
        assertThat(schemaExists()).isFalse();
        assertThat(runs()).isEmpty();

        liquibase(false);
        assertThat(tableExists()).isTrue();
    }

    /** DROP SCHEMA without CASCADE: a rollback never takes anything else that was put in the schema. */
    @Test
    void theRollbackRefusesWhenTheSchemaHoldsSomethingElse() throws Exception {
        liquibase(false);
        db.execute("CREATE TABLE telemetry.someone_elses (id int)");

        assertThatThrownBy(() -> liquibase(true)).hasStackTraceContaining("depend");

        assertThat(tableExists()).as("the refused rollback undid its own drop").isTrue();
        assertThat(db.queryForObject("SELECT to_regclass('telemetry.someone_elses') IS NOT NULL", Boolean.class))
            .isTrue();
        assertThat(runs()).containsExactly("EXECUTED");
    }

    @Test
    void aRowCountsAtLeastOneRequestAndIsNeverLastSeenBeforeItWasFirstSeen() throws Exception {
        liquibase(false);
        String insert = """
            INSERT INTO telemetry.client_route_use
                (user_id, route_family, user_agent, first_seen, last_seen, request_count)
            VALUES ('user000001', %s, '', now(), now() + %s, %s)""";

        db.update(insert.formatted("'GET /api/v1/myDetails'", "interval '1 minute'", "1"));

        assertThatThrownBy(() -> db.update(insert.formatted("'GET /a'", "interval '1 minute'", "0")))
            .hasStackTraceContaining("ck_client_route_use_count");
        assertThatThrownBy(() -> db.update(insert.formatted("'GET /b'", "interval '-1 minute'", "1")))
            .hasStackTraceContaining("ck_client_route_use_seen");
        assertThatThrownBy(() -> db.update(insert.formatted("'GET /api/v1/myDetails'", "interval '1 minute'", "1")))
            .as("one row per user, route family and user agent").hasStackTraceContaining("pk_client_route_use");
    }
}
