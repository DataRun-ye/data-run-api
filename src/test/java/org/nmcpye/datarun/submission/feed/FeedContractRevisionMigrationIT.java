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
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The contract's revision before its first publication (changeset d05), against PostgreSQL 16, after the feed's
 * earlier changesets: records of the old shape go, with what describes them, and the columns change in place; the
 * rollback restores the old shape; and a feed whose first publication has completed halts it, untouched. The comments
 * on schemas feed and feed_ops and on feed's five tables take DataRun's words, and the rollback gives back the first
 * changeset's.
 *
 * <p>The feed before the revision is built once, in a template database, since three Liquibase runs per test passed
 * the 15 s limit under load; each test runs on a fresh copy of it.</p>
 */
class FeedContractRevisionMigrationIT {

    static final String CHANGELOG = "config/liquibase/changelog/feed/20261127-feed-contract-revision.xml";
    static final String CHANGESET = "20261127-d05-feed-contract-revision";
    private static final String FIRST_PUBLICATION =
        "config/liquibase/changelog/feed/20261126-feed-first-publication.xml";
    /** A test changeset of another file, applied after d05 as the gap repair is at every start. */
    private static final String AFTER_D05 = "config/liquibase/test/feed-after-d05.xml";

    /**
     * The comments the first changeset (d01) gives schemas feed and feed_ops and feed's tables, in an outside copying
     * tool's words.
     */
    static final Map<String, String> D01_COMMENTS = Map.of(
        "feed", "The submission feed, contract version 1 (docs/features/submission-feed/contract.md): current state "
            + "for downstream analytics. Written only by the feed publisher.",
        "feed_ops", "The submission feed publisher's bookkeeping. Never granted, never part of the analytics copy.",
        "submission", "Stream submission: one record per submission, live or deleted; key id, cursor field position.",
        "submission_row", "Stream submission_row: one record per row ever published in a submission's current "
            + "record; key (submission_id, id), cursor field position.",
        "form_field", "Stream form_field (the dictionary): one record per field placement per form version; unique "
            + "(form_version_id, section_id, field_id), nulls not distinct.",
        "form_section", "Stream form_section (the dictionary): one record per section per form version; key "
            + "(form_version_id, section_id).",
        "freshness", "Stream freshness: how far each feed has got and what waits; one record per feed, key feed "
            + "(submissions).");

    /**
     * The same comments after the revision, in DataRun's words: feed tables, position, its reporting as the reader, and
     * feed_ops as the feed's internal operational state.
     */
    static final Map<String, String> REVISED_COMMENTS = Map.of(
        "feed", "The submission feed, contract version 1 (docs/features/submission-feed/contract.md): DataRun's "
            + "current-state read model of submissions, read by DataRun's reporting as the reader role. Written only "
            + "by the feed publisher.",
        "feed_ops", "The submission feed publisher's bookkeeping: the feed's internal operational state. Never "
            + "granted, and not part of the read model.",
        "submission", "Feed table submission: one record per submission, live or deleted; key id. A reader of what "
            + "changed reads position >= the last position it read.",
        "submission_row", "Feed table submission_row: one record per row ever published in a submission's current "
            + "record; key (submission_id, id). A reader of what changed reads position >= the last position it read.",
        "form_field", "Feed table form_field (the dictionary): one record per field placement per form version; "
            + "unique (form_version_id, section_id, field_id), nulls not distinct.",
        "form_section", "Feed table form_section (the dictionary): one record per section per form version; key "
            + "(form_version_id, section_id).",
        "freshness", "Feed table freshness: how far each feed has got and what waits; one record per feed, key feed "
            + "(submissions).");

    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16.2");

    /** The feed before the revision, built once; each test copies it. */
    private static final String BEFORE_REVISION = "feed_before_revision";
    private static final String UNDER_TEST = "feed_under_test";

    private static JdbcTemplate db;

    @BeforeAll
    static void buildTheFeedBeforeTheRevision() throws Exception {
        PG.start();
        JdbcTemplate server = new JdbcTemplate(new DriverManagerDataSource(PG.getJdbcUrl(), PG.getUsername(),
            PG.getPassword()));
        server.execute("CREATE DATABASE " + BEFORE_REVISION);
        liquibase(BEFORE_REVISION, FeedSchemaMigrationIT.CHANGELOG, false);
        liquibase(BEFORE_REVISION, FeedOpsMigrationIT.CHANGELOG, false);
        liquibase(BEFORE_REVISION, FIRST_PUBLICATION, false);
        db = new JdbcTemplate(new DriverManagerDataSource(url(UNDER_TEST), PG.getUsername(), PG.getPassword()));
    }

    @AfterAll
    static void stopDatabase() {
        PG.stop();
    }

    @BeforeEach
    void startFromTheFeedBeforeTheRevision() {
        JdbcTemplate server = new JdbcTemplate(new DriverManagerDataSource(PG.getJdbcUrl(), PG.getUsername(),
            PG.getPassword()));
        server.execute("DROP DATABASE IF EXISTS " + UNDER_TEST);
        server.execute("CREATE DATABASE " + UNDER_TEST + " TEMPLATE " + BEFORE_REVISION);
    }

    private static String url(String database) {
        return "jdbc:postgresql://" + PG.getHost() + ":" + PG.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT) + "/"
            + database;
    }

    /** One Liquibase run of one changelog on the database under test, as a fresh process would make it. */
    private static void liquibase(String changelog, boolean rollback) throws Exception {
        liquibase(UNDER_TEST, changelog, rollback);
    }

    private static void liquibase(String name, String changelog, boolean rollback) throws Exception {
        ChangeLogHistoryServiceFactory.getInstance().resetAll();
        Scope.getCurrentScope().getSingleton(FastCheckService.class).clearCache();
        try (Connection connection = DriverManager.getConnection(url(name), PG.getUsername(), PG.getPassword())) {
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

    /** The comments on schemas feed and feed_ops, and on each of feed's tables, by name. */
    private static Map<String, String> comments() {
        Map<String, String> comments = new TreeMap<>();
        db.query("""
            SELECT 'feed' AS name, obj_description('feed'::regnamespace, 'pg_namespace') AS comment
            UNION ALL
            SELECT 'feed_ops', obj_description('feed_ops'::regnamespace, 'pg_namespace')
            UNION ALL
            SELECT c.relname, obj_description(c.oid, 'pg_class')
            FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = 'feed' AND c.relkind = 'r'""",
            rs -> {
                comments.put(rs.getString("name"), rs.getString("comment"));
            });
        return comments;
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

    /**
     * The first changeset wrote the comments on schemas feed and feed_ops and on feed's tables in an outside copying
     * tool's words (streams, a cursor field, downstream analytics, the analytics copy). It is applied in production, so
     * the revision writes them again, and its rollback gives back the first changeset's.
     */
    @Test
    void theCommentsOnBothSchemasAndTheFeedTablesTakeDataRunsWordsAndTheRollbackGivesBackTheFirstChangesets()
        throws Exception {
        assertThat(comments()).as("before the revision: the first changeset's").isEqualTo(D01_COMMENTS);

        liquibase(CHANGELOG, false);

        assertThat(comments()).as("the revision's").isEqualTo(REVISED_COMMENTS);
        assertThat(String.join(" ", comments().values())).as("none of the outside tool's words")
            .doesNotContainPattern("(?i)stream|cursor|downstream|airbyte|sync|copy");

        liquibase(CHANGELOG, true);

        assertThat(comments()).as("the rollback gives back the first changeset's").isEqualTo(D01_COMMENTS);
    }

    /**
     * The rollback the release notes give: d05 alone, named by its own changelog file and a count of one, though
     * another changeset ran after it. Against master.xml a count of one would reach the gap repair, which runs last at
     * every start; against d05's file the count counts only its changesets.
     */
    @Test
    void aCountOfOneAgainstD05sOwnFileRollsBackD05ThoughAnotherChangesetRanAfterIt() throws Exception {
        liquibase(CHANGELOG, false);
        liquibase(AFTER_D05, false);
        assertThat(db.queryForList("SELECT id FROM databasechangelog ORDER BY orderexecuted DESC LIMIT 1",
            String.class)).as("d05 is not the newest changeset").containsExactly("test-feed-after-d05");

        liquibase(CHANGELOG, true);

        assertThat(columns("submission")).containsExactly(
            "activity_id NO", "assignment_id NO", "org_unit_id NO", "team_id NO");
        assertThat(db.queryForList("SELECT id FROM databasechangelog WHERE id IN (?, 'test-feed-after-d05')",
            String.class, CHANGESET)).as("d05 rolled back, the later changeset kept")
            .containsExactly("test-feed-after-d05");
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
