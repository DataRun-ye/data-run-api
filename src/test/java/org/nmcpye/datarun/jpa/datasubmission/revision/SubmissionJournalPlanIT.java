package org.nmcpye.datarun.jpa.datasubmission.revision;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The journal's head versions statement ({@link ItemReader#VERSIONS}), as the journal sends it, against a journal on
 * its own in PostgreSQL: each submission's head version, its newest accepted revision, is found by one backward probe
 * of the journal's primary key (submission, version), as its heads are, never by reading every revision of a
 * submission and aggregating them. An item of another type at the top of a stream is read past.
 */
class SubmissionJournalPlanIT {

    /** Submissions of the journal under test; submission {@code n} has the versions 0 to {@code n % 4}. */
    private static final int SUBMISSIONS = 20_000;
    private static final String PRIMARY_KEY = "pk_submission_revision";

    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16.2");

    private static JdbcTemplate db;

    @BeforeAll
    static void startDatabase() {
        PG.start();
        db = new JdbcTemplate(new DriverManagerDataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword()));
        db.execute("CREATE SCHEMA journal");
        db.execute("""
            CREATE TABLE journal.submission_revision (
              submission_id varchar(26) NOT NULL,
              version bigint NOT NULL,
              form_data jsonb,
              metadata jsonb NOT NULL,
              item_type varchar(16) NOT NULL DEFAULT 'REVISION',
              CONSTRAINT pk_submission_revision PRIMARY KEY (submission_id, version))""");
        db.update("""
            INSERT INTO journal.submission_revision (submission_id, version, form_data, metadata)
            SELECT 'S' || lpad(n::text, 25, '0'), v, '{}'::jsonb, jsonb_build_object('note', repeat('x', 400))
            FROM generate_series(1, ?) AS n
            CROSS JOIN LATERAL generate_series(0, n % 4) AS v""", SUBMISSIONS);
        // a later image's hold on top of submission 5's stream
        db.update("""
            INSERT INTO journal.submission_revision (submission_id, version, form_data, metadata, item_type)
            VALUES ('S' || lpad('5', 25, '0'), 2, '{}'::jsonb, '{}'::jsonb, 'HOLD')""");
    }

    @AfterAll
    static void stopDatabase() {
        PG.stop();
    }

    private static String id(int n) {
        return "S" + String.format("%025d", n);
    }

    @Test
    void eachHeadVersionIsTheNewestFoundByOneProbeOfThePrimaryKey() throws Exception {
        NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(db);
        SubmissionJournal reader = new SubmissionJournal(jdbc);
        List<String> named = List.of(id(4), id(5), id(6), id(7), id(SUBMISSIONS + 1));

        assertThat(reader.versions(named)).as("the newest accepted version of each, none for a submission without one")
            .containsExactlyInAnyOrderEntriesOf(Map.of(id(4), 0L, id(5), 1L, id(6), 2L, id(7), 3L));

        for (boolean analysed : List.of(false, true)) {
            if (analysed) {
                db.execute("ANALYZE journal.submission_revision");
            }
            String explained = jdbc.queryForObject("EXPLAIN (ANALYZE, FORMAT JSON) " + ItemReader.VERSIONS,
                new MapSqlParameterSource("ids", Set.copyOf(named)), String.class);
            List<Node> nodes = new ArrayList<>();
            collect(new ObjectMapper().readTree(explained).get(0).get("Plan"), null, nodes);
            String as = analysed ? "analysed" : "before ANALYZE";

            assertThat(nodes).as(as + ": no aggregate, no sequential read of the journal")
                .noneMatch(node -> node.type().equals("Aggregate"))
                .noneMatch(node -> node.type().equals("Seq Scan")
                    && "submission_revision".equals(node.plan().path("Relation Name").asText(null)));
            assertThat(nodes).as(as + ": the journal is read through its primary key only")
                .filteredOn(node -> "submission_revision".equals(node.plan().path("Relation Name").asText(null)))
                .singleElement()
                .satisfies(probe -> {
                    assertThat(probe.type()).isIn("Index Scan", "Index Only Scan");
                    assertThat(probe.plan().path("Index Name").asText()).isEqualTo(PRIMARY_KEY);
                    assertThat(probe.plan().path("Scan Direction").asText()).as("newest first").isEqualTo("Backward");
                    assertThat(probe.parent()).as("one row each").isEqualTo("Limit");
                    assertThat(probe.plan().path("Actual Loops").asInt()).as("one probe per submission named")
                        .isEqualTo(named.size());
                    assertThat(probe.plan().path("Actual Rows").asDouble()).as("at most one row a probe")
                        .isLessThanOrEqualTo(1.0);
                });
        }
    }

    /** A plan node, its type, and its parent's type. */
    private record Node(String type, String parent, JsonNode plan) {
    }

    private static void collect(JsonNode plan, String parent, List<Node> nodes) {
        String type = plan.path("Node Type").asText();
        nodes.add(new Node(type, parent, plan));
        for (JsonNode child : plan.path("Plans")) {
            collect(child, type, nodes);
        }
    }
}
