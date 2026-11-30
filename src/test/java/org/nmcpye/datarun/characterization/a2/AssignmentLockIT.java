package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.zaxxer.hikari.HikariDataSource;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.stubbing.Answer;
import org.nmcpye.datarun.characterization.a2.A2Payloads.Group;
import org.nmcpye.datarun.common.uidgenerate.CodeGenerator;
import org.nmcpye.datarun.jpa.assignment.Assignment;
import org.nmcpye.datarun.jpa.assignment.service.AssignmentScopeGuard;
import org.nmcpye.datarun.jpa.datasubmission.DataSubmission;
import org.nmcpye.datarun.jpa.datasubmission.command.SubmissionUploads;
import org.nmcpye.datarun.jpa.datasubmission.service.DataSubmissionService;
import org.nmcpye.datarun.jpa.intake.SubmissionIntake;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G3;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.item;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.ordinary;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.uid;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ACTIVITY;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ADMIN;
import static org.nmcpye.datarun.characterization.a2.A2Seed.EDITOR;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FORM_A;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_THREE;
import static org.nmcpye.datarun.characterization.a2.A2Seed.TEAM_TWO;
import static org.nmcpye.datarun.characterization.a2.A2Seed.VILLAGE_4;
import static org.nmcpye.datarun.characterization.a2.A2Seed.version;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * The assignment lock, with real transactions ({@code AssignmentLock}): an upload and an admin save of the same
 * assignment wait for each other, so no submission or held upload is saved with a copy of a team its assignment no
 * longer has. Each test holds one writer still inside its transaction, at a call a spy holds, starts the other, and
 * watches PostgreSQL: the other waits on the assignment's row. Then the first goes on, and both finish.
 * <ul>
 *   <li>An upload first, on either route: the admin's re-point of its unused assignment waits, then finds the
 *       upload's submission and is refused (E1124).</li>
 *   <li>A re-point first, on either route: the upload waits, then copies the new team.</li>
 *   <li>A held upload whose assignment is re-pointed between its checked save and its hold is checked again, and held
 *       with the new team.</li>
 * </ul>
 * Without the lock the second writer did not wait, and the submission or held upload kept the old team while its
 * assignment had the new one.
 *
 * <p>The bound: a holder that never lets go of the assignment's row fails a waiting upload item, and a waiting admin
 * save, once the submission lock's bound passes (5 s, {@code datarun.submissions.lock-timeout}).</p>
 *
 * <p>Not a golden: it reuses the A2 seed, through the production filter chain, with a pool of four connections, so
 * that the waiting writer waits on the assignment's row and not for a connection. Its assignment, of team two in
 * village 4, is made for each test and removed after it; it is re-pointed to team three, which has no assignment
 * there.</p>
 */
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=4")
class AssignmentLockIT extends A2GoldenSupport {

    private static final long WAIT_SECONDS = 10;
    /** The submission lock's bound when nothing sets it, which bounds the assignment lock too. */
    private static final Duration BOUND = Duration.ofSeconds(5);
    private static final String ASSIGNMENT = "a2AsgLock01";
    private static final String V1 = "/api/v1/assignments";
    /** Sessions whose locking read of an assignment waits, as PostgreSQL shows them, by the lock they ask for. */
    private static final String WAITING = """
        SELECT count(*) FROM pg_stat_activity
        WHERE datname = current_database() AND state = 'active' AND wait_event_type = 'Lock'
          AND query ILIKE ?""";
    private static final String TO_CHANGE = "%from assignment%for update%";
    private static final String TO_SHARE = "%from assignment%for key share%";

    /** Holds an upload at its save, inside its transaction, after it shared the assignment and copied it. */
    @MockitoSpyBean
    private DataSubmissionService submissionService;

    /** Holds an admin save after its check, inside its transaction, while it holds the assignment's lock. */
    @MockitoSpyBean
    private AssignmentScopeGuard guard;

    /** Holds a held upload between its checked save, rolled back, and its hold. */
    @MockitoSpyBean
    private SubmissionIntake intake;

    @Autowired
    private DataSource dataSource;

    private ExecutorService writers;
    private HeldStill held;
    /** This test's id for the assignment, minted as the admin's tools mint them. */
    private String id;

    @BeforeEach
    void anUnusedAssignmentOfTeamTwo() throws Exception {
        writers = Executors.newCachedThreadPool();
        held = new HeldStill();
        id = CodeGenerator.nextUlid();
        assertThat(save(post(V1), assignment(TEAM_TWO)).getStatus()).isEqualTo(200);
    }

    /** Lets a held writer go before the clean-up removes what it wrote, whatever the test found. */
    @AfterEach
    void stopWritersAndRemoveTheAssignment() throws Exception {
        held.release();
        writers.shutdown();
        assertThat(writers.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS)).as("the writers finished").isTrue();
        inTransaction(() -> jdbc.update("DELETE FROM assignment WHERE uid = :uid", Map.of("uid", ASSIGNMENT)));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Group.class, names = {"G3", "G0"})
    void anAdminRePointWaitsForAnUploadAndIsThenRefused(Group route) throws Exception {
        String uid = uid("lockUp" + route.name());
        doAnswer(held.thenTheRealMethod()).when(submissionService).upsert(withUid(uid), any(), any(), any());

        CompletableFuture<MockHttpServletResponse> upload = run(() -> upload(route, EDITOR, uid));
        held.awaitReached();
        CompletableFuture<MockHttpServletResponse> rePoint = run(() -> rePoint(TEAM_THREE));
        boolean waited = waitsOn(rePoint, TO_CHANGE);
        held.release();

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(waited).as("the re-point waited on the assignment while the upload saved under it")
                .isTrue();
            soft.assertThat(phoneAnswer(get(upload))).as("the upload").isEqualTo(created(uid));
            soft.assertThat(refusal(get(rePoint))).as("the re-point").isEqualTo("400 E1124");
            soft.assertThat(team()).as("the assignment's team").isEqualTo(TEAM_TWO);
            soft.assertThat(copiedTeam(uid)).as("the submission's copied team").isEqualTo(TEAM_TWO);
        });
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Group.class, names = {"G3", "G0"})
    void anUploadWaitsForAnAdminRePointAndCopiesTheNewTeam(Group route) throws Exception {
        String uid = uid("lockRe" + route.name());
        doAnswer(held.afterTheRealMethod()).when(guard).validateScopeUpdate(
            argThat(this::isTheAssignment), any(), any(), any(), any());

        CompletableFuture<MockHttpServletResponse> rePoint = run(() -> rePoint(TEAM_THREE));
        held.awaitReached();
        // An admin's upload, which no access check stops: what it copies is what it read.
        CompletableFuture<MockHttpServletResponse> upload = run(() -> upload(route, ADMIN, uid));
        boolean waited = waitsOn(upload, TO_SHARE);
        held.release();

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(waited).as("the upload waited on the assignment while the re-point held it").isTrue();
            soft.assertThat(get(rePoint).getStatus()).as("the re-point").isEqualTo(200);
            soft.assertThat(phoneAnswer(get(upload))).as("the upload").isEqualTo(created(uid));
            soft.assertThat(team()).as("the assignment's team").isEqualTo(TEAM_THREE);
            soft.assertThat(copiedTeam(uid)).as("the submission's copied team").isEqualTo(TEAM_THREE);
        });
    }

    @Test
    void aHeldUploadWhoseAssignmentIsRePointedBeforeItsHoldIsCheckedAgainAndHeldWithTheNewTeam() throws Exception {
        goLiveRules.put(ACTIVITY, null, null, Instant.parse("2099-01-01T00:00:00Z"), null, "a2-test");
        String uid = uid("lockHeld");
        doAnswer(held.thenTheRealMethod()).when(intake).hold(eq(uid), any(), any());

        CompletableFuture<MockHttpServletResponse> upload = run(() -> upload(G3, ADMIN, uid));
        held.awaitReached();
        MockHttpServletResponse rePoint = rePoint(TEAM_THREE);
        held.release();

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(rePoint.getStatus()).as("the re-point, before anything was kept under the assignment")
                .isEqualTo(200);
            soft.assertThat(phoneAnswer(get(upload))).as("the upload, held, shows as sent").isEqualTo(created(uid));
            soft.assertThat(jdbc.queryForObject(
                    "SELECT state || ' ' || reason || ' ' || team_uid FROM held_submission WHERE uid = :uid",
                    Map.of("uid", uid), String.class))
                .as("the held upload and its copied team").isEqualTo("HELD BEFORE_GO_LIVE " + TEAM_THREE);
            soft.assertThat(team()).as("the assignment's team").isEqualTo(TEAM_THREE);
        });
    }

    @Test
    void aStalledHolderOfTheAssignmentFailsAWaitingUploadOnceTheBoundPasses() throws Exception {
        String uid = uid("lockStallUp");
        Timed upload;
        try (Holder ignored = holdTheAssignment("FOR UPDATE")) {
            upload = getTimed(timed(() -> upload(G3, EDITOR, uid)));
        }

        assertThat(json.readTree(upload.response().getContentAsString(StandardCharsets.UTF_8))
            .path("failed").path(uid).asText()).isEqualTo(SubmissionUploads.UNEXPECTED_FAILURE);
        assertThat(upload.took()).isBetween(BOUND, BOUND.plusSeconds(4));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM data_submission WHERE uid = :uid", Map.of("uid", uid),
            Long.class)).as("nothing saved").isZero();
    }

    @Test
    void aStalledHolderOfTheAssignmentFailsAWaitingAdminSaveOnceTheBoundPasses() throws Exception {
        Timed rePoint;
        try (Holder ignored = holdTheAssignment("FOR KEY SHARE")) {
            rePoint = getTimed(timed(() -> rePoint(TEAM_THREE)));
        }

        assertThat(rePoint.response().getStatus()).isEqualTo(409);
        assertThat(rePoint.took()).isBetween(BOUND, BOUND.plusSeconds(4));
        assertThat(team()).as("nothing saved").isEqualTo(TEAM_TWO);
    }

    // ---------------------------------------------------------------- helpers

    private boolean isTheAssignment(Assignment assignment) {
        return assignment != null && ASSIGNMENT.equals(assignment.getUid());
    }

    private static DataSubmission withUid(String uid) {
        return argThat(submission -> submission != null && uid.equals(submission.getUid()));
    }

    private ObjectNode assignment(String team) {
        ObjectNode assignment = json.createObjectNode()
            .put("id", id)
            .put("uid", ASSIGNMENT)
            .put("name", "a2 assignment " + ASSIGNMENT)
            .put("startDay", 1)
            .put("deleted", false);
        // References by id and uid, as the admin's tools send them: a create resolves them by id only.
        assignment.set("activity", reference("activity", ACTIVITY));
        assignment.set("team", reference("team", team));
        assignment.set("orgUnit", reference("org_unit", VILLAGE_4));
        assignment.set("forms", json.createArrayNode().add(FORM_A));
        return assignment;
    }

    private ObjectNode reference(String table, String uid) {
        String referenceId = jdbc.queryForObject("SELECT id FROM " + table + " WHERE uid = :uid", Map.of("uid", uid),
            String.class);
        return json.createObjectNode().put("id", referenceId).put("uid", uid);
    }

    private MockHttpServletResponse rePoint(String team) throws Exception {
        return save(put(V1 + "/" + ASSIGNMENT), assignment(team));
    }

    private MockHttpServletResponse save(
        MockHttpServletRequestBuilder request, JsonNode body)
        throws Exception {
        return mvc.perform(request
                .contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, ADMIN))
                .content(json.writeValueAsString(body)))
            .andReturn().getResponse();
    }

    /** An upload on a route: G3 the versioned one, as 6.1.2 sends it; G0 the legacy one, as apps before 6.0.2. */
    private MockHttpServletResponse upload(Group route, String login, String uid) throws Exception {
        A2Payloads.Item item = item(route, uid, FORM_A, version("FORM_A.v1"), ASSIGNMENT,
            ordinary(route, uid, "first", "r1", "s1", 1));
        MockHttpServletRequestBuilder request = post(route.route())
            .contentType(MediaType.APPLICATION_JSON)
            .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, login))
            .content(json.writeValueAsString(A2Payloads.body(item)));
        route.headers().forEach(request::header);
        return mvc.perform(request).andReturn().getResponse();
    }

    private String team() {
        return jdbc.queryForObject(
            "SELECT t.uid FROM assignment a JOIN team t ON t.id = a.team_id WHERE a.uid = :uid",
            Map.of("uid", ASSIGNMENT), String.class);
    }

    private String copiedTeam(String uid) {
        return jdbc.queryForObject("SELECT team_uid FROM data_submission WHERE uid = :uid", Map.of("uid", uid),
            String.class);
    }

    private String refusal(MockHttpServletResponse response) {
        try {
            return response.getStatus() + " " + json.readTree(response.getContentAsString(StandardCharsets.UTF_8))
                .at("/error/error_code").asText();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** What the phone applies for its upload item: the status and the three lists. */
    private String phoneAnswer(MockHttpServletResponse response) {
        try {
            JsonNode answer = json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
            return response.getStatus() + " created=" + answer.path("created") + " updated=" + answer.path("updated")
                + " failed=" + answer.path("failed");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String created(String uid) {
        return "200 created=[\"" + uid + "\"] updated=[] failed={}";
    }

    private CompletableFuture<MockHttpServletResponse> run(Callable<MockHttpServletResponse> request) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return request.call();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }, writers);
    }

    private static MockHttpServletResponse get(CompletableFuture<MockHttpServletResponse> response) {
        try {
            return response.get(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** A request's answer and how long it took. */
    private record Timed(MockHttpServletResponse response, Duration took) {
    }

    private CompletableFuture<Timed> timed(Callable<MockHttpServletResponse> request) {
        return CompletableFuture.supplyAsync(() -> {
            long started = System.nanoTime();
            try {
                MockHttpServletResponse response = request.call();
                return new Timed(response, Duration.ofNanos(System.nanoTime() - started));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }, writers);
    }

    private static Timed getTimed(CompletableFuture<Timed> timed) {
        try {
            return timed.get(BOUND.multipliedBy(2).toSeconds() + WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Whether the other writer comes to wait for the lock it asks for on an assignment (its locking read waits, as
     * PostgreSQL shows in {@code pg_stat_activity}) while still unfinished; false when it finishes first, or never
     * waits.
     */
    private boolean waitsOn(CompletableFuture<?> other, String lock) throws Exception {
        try (Connection watcher = connect(); PreparedStatement waiting = watcher.prepareStatement(WAITING)) {
            waiting.setString(1, lock);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
            while (System.nanoTime() < deadline && !other.isDone()) {
                try (ResultSet count = waiting.executeQuery()) {
                    if (count.next() && count.getInt(1) > 0) {
                        return !other.isDone();
                    }
                }
                Thread.sleep(20);
            }
        }
        return false;
    }

    /** A session of its own that locks the assignment's row and holds it until closed, as open psql would. */
    private Holder holdTheAssignment(String lock) throws Exception {
        Connection holder = connect();
        holder.setAutoCommit(false);
        try (PreparedStatement locking = holder.prepareStatement(
            "SELECT 1 FROM assignment WHERE uid = ? " + lock)) {
            locking.setString(1, ASSIGNMENT);
            try (ResultSet locked = locking.executeQuery()) {
                assertThat(locked.next()).as("the holder locked the assignment").isTrue();
            }
        }
        return new Holder(holder);
    }

    /** Lets go of the assignment: rolls the holder's transaction back. */
    private record Holder(Connection connection) implements AutoCloseable {
        @Override
        public void close() throws SQLException {
            try {
                connection.rollback();
            } finally {
                connection.close();
            }
        }
    }

    private Connection connect() throws SQLException {
        // A connection of its own: the pool's are the writers'.
        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
        return DriverManager.getConnection(pool.getJdbcUrl(), pool.getUsername(), pool.getPassword());
    }

    /**
     * Holds the first call it answers still, inside the caller's transaction, until released, before or after the
     * real method; every later call runs the real method only.
     */
    private static final class HeldStill {
        private final CountDownLatch reached = new CountDownLatch(1);
        private final CountDownLatch released = new CountDownLatch(1);
        private final AtomicBoolean taken = new AtomicBoolean();

        Answer<Object> thenTheRealMethod() {
            return invocation -> {
                holdIfFirst();
                return invocation.callRealMethod();
            };
        }

        Answer<Object> afterTheRealMethod() {
            return invocation -> {
                Object result = invocation.callRealMethod();
                holdIfFirst();
                return result;
            };
        }

        private void holdIfFirst() throws InterruptedException {
            if (taken.compareAndSet(false, true)) {
                reached.countDown();
                if (!released.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("The held writer was never released");
                }
            }
        }

        void awaitReached() throws InterruptedException {
            assertThat(reached.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("the held writer reached the held call")
                .isTrue();
        }

        void release() {
            released.countDown();
        }
    }
}
