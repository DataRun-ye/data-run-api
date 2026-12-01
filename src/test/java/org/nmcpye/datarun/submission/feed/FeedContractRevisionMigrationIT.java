package org.nmcpye.datarun.submission.feed;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The contract's revision before its first publication (changeset d05), against PostgreSQL 16, after the feed's
 * earlier changesets: records of the old shape go, with what describes them, and the columns change in place; the
 * rollback restores the old shape; and a feed whose first publication has completed halts it, untouched.
 */
class FeedContractRevisionMigrationIT {

    static final String CHANGELOG = "config/liquibase/changelog/feed/20261127-feed-contract-revision.xml";
    static final String CHANGESET = "20261127-d05-feed-contract-revision";
    private static final String FIRST_PUBLICATION =
        "config/liquibase/changelog/feed/20261126-feed-first-publication.xml";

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
    void startFromTheFeedBeforeTheRevision() throws Exception {
        db.execute("DROP SCHEMA IF EXISTS feed CASCADE");
        db.execute("DROP SCHEMA IF EXISTS feed_ops CASCADE");
        db.execute("DROP TABLE IF EXISTS databasechangelog");
        db.execute("DROP TABLE IF EXISTS databasechangeloglock");
        liquibase(FeedSchemaMigrationIT.CHANGELOG, false);
        liquibase(FeedOpsMigrationIT.CHANGELOG, false);
        liquibase(FIRST_PUBLICATION, false);
    }

    /** One Liquibase run of one changelog, as a fresh process would make it. */
    private static void liquibase(String changelog, boolean rollback) throws Exception {
        ChangeLogHistoryServiceFactory.getInstance().resetAll();
        Scope.getCurrentScope().getSingleton(FastCheckService.class).clearCache();
        try (Connection connection = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())) {
            Database database = DatabaseFactory.getInstance()
                .findCorrectDatabaseImplementation(new JdbcConnection(connection));
            Liquibase liquibase = new Liquibase(changelog, new ClassLoaderResourceAccessor(), database);
            if (rollback) {
                liquibase.rollback(1, (String) null);
            } else {
                liquibase.update(new Contexts(), new LabelExpression());
            }
        }
    }

    private static List<String> columns(String table) {
        return db.queryForList("""
            SELECT column_name || ' ' || is_nullable
            FROM information_schema.columns
            WHERE table_schema = 'feed' AND table_name = ?
              AND column_name IN ('activity_id', 'subject_type', 'subject_id', 'assignment_id', 'team_id',
                                  'org_unit_id', 'created_by_user_id', 'unresolved_values')
            ORDER BY column_name""", String.class, table);
    }

    private static long count(String table) {
        Long n = db.queryForObject("SELECT count(*) FROM " + table, Long.class);
        return n == null ? 0 : n;
    }

    /**
     * A record and a row of the old shape, with a flag count, a republish mark, a first publication under way and a
     * pending change.
     */
    private static void oldShapeRecords() {
        db.update("""
            INSERT INTO feed.submission (position, version, created_at, changed_at, published_at, deleted, id, form_id,
                                         assignment_id, team_id, org_unit_id, activity_id, field_values)
            VALUES (nextval('feed.position_seq'), 0, now(), now(), now(), false, 's1', 'f', 'a', 't', 'o', 'c',
                    '{}')""");
        db.update("""
            INSERT INTO feed.submission_row (position, changed_in_version, published_at, row_index, deleted,
                                             submission_id, id, id_origin, section_id, field_values)
            VALUES (nextval('feed.position_seq'), 0, now(), 1, false, 's1', 'r1', 'STORED', 'x', '{}')""");
        db.update("INSERT INTO feed_ops.normalization_flags (submission_id, version, flags) VALUES ('s1', 0, '{}')");
        db.update("INSERT INTO feed_ops.republish (submission_id, marked_at) VALUES ('s1', now())");
        db.update("INSERT INTO feed_ops.first_publication (requested_at, mark) VALUES (now(), 's1')");
        db.update("""
            INSERT INTO feed_ops.pending (submission_id, attempts, reason, first_failed_at, last_failed_at,
                                          next_attempt_at)
            VALUES ('s2', 1, 'TIMEOUT', now(), now(), now())""");
    }

    @Test
    void recordsOfTheOldShapeGoWithWhatDescribesThemAndTheColumnsChangeInPlace() throws Exception {
        oldShapeRecords();

        liquibase(CHANGELOG, false);

        assertThat(count("feed.submission")).isZero();
        assertThat(count("feed.submission_row")).isZero();
        assertThat(count("feed_ops.normalization_flags")).isZero();
        assertThat(count("feed_ops.republish")).isZero();
        assertThat(count("feed_ops.first_publication"))
            .as("a first publication under way is removed; it does not restart by itself, an operator starts it again")
            .isZero();
        assertThat(count("feed_ops.pending")).as("pending changes stay, published in the new shape").isEqualTo(1);
        assertThat(columns("submission")).containsExactly(
            "activity_id NO", "assignment_id YES", "created_by_user_id YES", "subject_id YES", "subject_type YES",
            "team_id YES", "unresolved_values YES");
        assertThat(columns("submission_row")).containsExactly("unresolved_values YES");
        assertThat(db.queryForList("SELECT exectype FROM databasechangelog WHERE id = ?", String.class, CHANGESET))
            .containsExactly("EXECUTED");
    }

    @Test
    void theRollbackRestoresTheOldShapeAndTheFirstPublicationIsNoLongerComplete() throws Exception {
        liquibase(CHANGELOG, false);
        db.update("""
            INSERT INTO feed.submission (position, version, created_at, changed_at, published_at, deleted, id, form_id,
                                         activity_id, created_by_user_id, field_values, unresolved_values)
            VALUES (nextval('feed.position_seq'), 0, now(), now(), now(), false, 's1', 'f', 'c', 'u', '{}', '{}')""");
        db.update("""
            INSERT INTO feed.freshness (feed, backlog, pending, dead, checked_at, first_publication_completed_at)
            VALUES ('submissions', 0, 0, 0, now(), now())""");

        liquibase(CHANGELOG, true);

        assertThat(count("feed.submission")).isZero();
        assertThat(columns("submission")).containsExactly(
            "activity_id NO", "assignment_id NO", "org_unit_id NO", "team_id NO");
        assertThat(columns("submission_row")).isEmpty();
        assertThat(db.queryForObject("SELECT first_publication_completed_at IS NULL FROM feed.freshness",
            Boolean.class)).isTrue();
        assertThat(db.queryForList("SELECT id FROM databasechangelog WHERE id = ?", String.class, CHANGESET))
            .isEmpty();
    }

    @Test
    void aFeedWhoseFirstPublicationHasCompletedHaltsItUntouched() {
        oldShapeRecords();
        db.update("""
            INSERT INTO feed.freshness (feed, backlog, pending, dead, checked_at, first_publication_completed_at)
            VALUES ('submissions', 0, 0, 0, now(), now())""");

        assertThatThrownBy(() -> liquibase(CHANGELOG, false)).hasStackTraceContaining("changes additively only");

        assertThat(count("feed.submission")).isEqualTo(1);
        assertThat(columns("submission")).containsExactly(
            "activity_id NO", "assignment_id NO", "org_unit_id NO", "team_id NO");
        assertThat(db.queryForList("SELECT id FROM databasechangelog WHERE id = ?", String.class, CHANGESET))
            .isEmpty();
    }
}
