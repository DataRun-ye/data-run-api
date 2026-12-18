package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.characterization.a2.A2Payloads.Group;
import org.nmcpye.datarun.characterization.a2.A2Payloads.Item;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G1;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G3;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.item;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.ordinary;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.uid;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ADMIN;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T1_V1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T3_V3;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T5_V1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.DELETER;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_2;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_3;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FORM_A;
import static org.nmcpye.datarun.characterization.a2.A2Seed.version;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * An upload of a stored record by its creator, who lacks {@code edit} on it, through the production filter chain with
 * real tokens: a copy identical to the stored state is answered {@code updated} and writes nothing; a changed copy is
 * never applied, but kept in the held-upload store as {@code CHANGED_WITHOUT_EDIT} and answered {@code updated}, so the
 * phone marks it sent. A new record, a holder of {@code edit}, an administrator and another user's record keep their
 * rules. Both upload routes behave the same. Team three (field3) holds only {@code ADD_SUBMISSIONS}; team one (field1,
 * field2) holds add and edit, and team five (the deleter) add, edit and delete. Not a golden: it reuses the A2 seed.
 */
class ChangeWithoutEditIT extends A2GoldenSupport {

    private static final String FIELD_3_ID = "a2-user-field3";
    private static final String HELD_ROUTE = "/api/v1/admin/heldSubmissions";

    @Test
    void aNewRecordIsCreatedAsBefore() throws Exception {
        String uid = uid("cwe01");

        JsonNode answer = upload(G3, FIELD_3, first(G3, uid));

        assertThat(answer.path("created")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(answer.path("failed").size()).isZero();
        assertThat(lockVersion(uid)).isZero();
        assertThat(held(uid)).isNull();
    }

    @Test
    void anIdenticalResendIsAnsweredUpdatedAndWritesNothing() throws Exception {
        String uid = uid("cwe02");
        upload(G3, FIELD_3, first(G3, uid));
        String document = document(uid);

        JsonNode answer = upload(G3, FIELD_3, first(G3, uid));

        assertThat(answer.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(answer.path("failed").size()).isZero();
        assertThat(lockVersion(uid)).as("no new revision").isZero();
        assertThat(revisions(uid)).isEqualTo(1);
        assertThat(outboxRows(uid)).isEqualTo(1);
        assertThat(document(uid)).isEqualTo(document);
        assertThat(held(uid)).isNull();
    }

    /**
     * Identical is the conflict comparison's: rows' structure keys are left out, so a copy that differs only in its
     * rows' metadata changes nothing and writes nothing, where the save would have rewritten the rows.
     */
    @Test
    void aCopyThatDiffersOnlyInItsRowsMetadataIsIdentical() throws Exception {
        String uid = uid("cwe03");
        upload(G3, FIELD_3, first(G3, uid));
        Item renumbered = item(G3, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T3_V3,
            ordinary(G3, uid, "first", "r1", "s1", 7));

        JsonNode answer = upload(G3, FIELD_3, renumbered);

        assertThat(answer.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(lockVersion(uid)).isZero();
        assertThat(held(uid)).isNull();
    }

    @Test
    void aChangedResendWithoutEditIsHeldAndTheRecordStaysAsItWas() throws Exception {
        String uid = uid("cwe04");
        upload(G3, FIELD_3, first(G3, uid));
        String document = document(uid);

        JsonNode answer = upload(G3, FIELD_3, changed(G3, uid, "second"));

        assertThat(answer.path("updated")).as("the phone marks it sent").extracting(JsonNode::asText)
            .containsExactly(uid);
        assertThat(answer.path("created").size()).isZero();
        assertThat(answer.path("failed").size()).isZero();
        assertThat(lockVersion(uid)).as("never applied").isZero();
        assertThat(document(uid)).isEqualTo(document);
        assertThat(revisions(uid)).isEqualTo(1);
        assertThat(outboxRows(uid)).isEqualTo(1);
        Map<String, Object> held = held(uid);
        assertThat(held).containsEntry("reason", "CHANGED_WITHOUT_EDIT").containsEntry("state", "HELD")
            .containsEntry("submitted_by_user_id", FIELD_3_ID).containsEntry("assignment_uid", ASSIGN_T3_V3)
            .containsEntry("form_uid", FORM_A).containsEntry("name", "second");

        JsonNode listed = admin(get(HELD_ROUTE).param("reason", "CHANGED_WITHOUT_EDIT"));
        assertThat(listed).extracting(row -> row.path("uid").asText()).contains(uid);
        JsonNode one = admin(get(HELD_ROUTE + "/" + uid));
        assertThat(one.path("reason").asText()).isEqualTo("CHANGED_WITHOUT_EDIT");
        assertThat(one.path("payload").path("formData").path("main").path("a2_name").asText())
            .as("the copy as received").isEqualTo("second");
    }

    @Test
    void aChangedResendWithEditIsApplied() throws Exception {
        String uid = uid("cwe05");
        upload(G3, DELETER, item(G3, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T5_V1,
            ordinary(G3, uid, "first", "r1", "s1", 1)));

        JsonNode answer = upload(G3, DELETER, item(G3, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T5_V1,
            ordinary(G3, uid, "second", "r1", "s1", 1)));

        assertThat(answer.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(lockVersion(uid)).isEqualTo(1);
        assertThat(name(uid)).isEqualTo("second");
        assertThat(held(uid)).isNull();
    }

    @Test
    void anAdministratorsChangeIsApplied() throws Exception {
        String uid = uid("cwe06");
        upload(G3, FIELD_3, first(G3, uid));

        JsonNode answer = upload(G3, ADMIN, changed(G3, uid, "by admin"));

        assertThat(answer.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(lockVersion(uid)).isEqualTo(1);
        assertThat(name(uid)).isEqualTo("by admin");
        assertThat(held(uid)).isNull();
    }

    /** Edit covers one's own records only: another user's still needs edit "from users" (E4126), as today. */
    @Test
    void anotherUsersRecordKeepsTodaysRule() throws Exception {
        String uid = uid("cwe07");
        upload(G3, FIELD_1, item(G3, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T1_V1,
            ordinary(G3, uid, "first", "r1", "s1", 1)));

        JsonNode answer = upload(G3, FIELD_2, item(G3, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T1_V1,
            ordinary(G3, uid, "by teammate", "r1", "s1", 1)));

        assertThat(answer.path("failed").path(uid).asText()).startsWith("E4126");
        assertThat(lockVersion(uid)).isZero();
        assertThat(held(uid)).isNull();
    }

    @Test
    void theLegacyRouteBehavesTheSame() throws Exception {
        String uid = uid("cwe08");
        JsonNode created = upload(G1, FIELD_3, first(G1, uid));
        assertThat(created.path("created")).extracting(JsonNode::asText).containsExactly(uid);
        String document = document(uid);

        JsonNode identical = upload(G1, FIELD_3, first(G1, uid));
        assertThat(identical.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(held(uid)).isNull();

        JsonNode answer = upload(G1, FIELD_3, changed(G1, uid, "second"));

        assertThat(answer.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(answer.path("failed").size()).isZero();
        assertThat(lockVersion(uid)).isZero();
        assertThat(document(uid)).isEqualTo(document);
        assertThat(held(uid)).containsEntry("reason", "CHANGED_WITHOUT_EDIT").containsEntry("state", "HELD")
            .containsEntry("submitted_by_user_id", FIELD_3_ID).containsEntry("assignment_uid", ASSIGN_T3_V3)
            .containsEntry("name", "second");
    }

    @Test
    void aMixedBatchAnswersEachItemByItsOwnRule() throws Exception {
        String fresh = uid("cwe09");
        String same = uid("cwe10");
        String edited = uid("cwe11");
        upload(G3, FIELD_3, first(G3, same), first(G3, edited));

        JsonNode answer = upload(G3, FIELD_3, first(G3, fresh), first(G3, same), changed(G3, edited, "second"));

        assertThat(answer.path("created")).extracting(JsonNode::asText).containsExactly(fresh);
        assertThat(answer.path("updated")).extracting(JsonNode::asText).containsExactly(same, edited);
        assertThat(answer.path("failed").size()).isZero();
        assertThat(lockVersion(fresh)).isZero();
        assertThat(lockVersion(same)).isZero();
        assertThat(lockVersion(edited)).isZero();
        assertThat(held(fresh)).isNull();
        assertThat(held(same)).isNull();
        assertThat(held(edited)).containsEntry("reason", "CHANGED_WITHOUT_EDIT");
    }

    @Test
    void theSameChangedCopySentTwiceIsHeldOnce() throws Exception {
        String uid = uid("cwe12");
        upload(G3, FIELD_3, first(G3, uid));

        JsonNode once = upload(G3, FIELD_3, changed(G3, uid, "second"));
        JsonNode twice = upload(G3, FIELD_3, changed(G3, uid, "second"));

        assertThat(once.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(twice.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(twice.path("failed").size()).isZero();
        assertThat(lockVersion(uid)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM held_submission WHERE uid = :uid", Map.of("uid", uid),
            Long.class)).isEqualTo(1L);
        assertThat(held(uid)).containsEntry("state", "HELD").containsEntry("name", "second");
    }

    /**
     * A held change is never released into the data: its record exists, so a release marks it superseded. The next
     * change the creator sends is kept again, the row held once more with the new copy, so the phone is never refused.
     */
    @Test
    void aReleasedChangeIsSupersededAndTheNextChangeIsKeptAgain() throws Exception {
        String uid = uid("cwe13");
        upload(G3, FIELD_3, first(G3, uid));
        upload(G3, FIELD_3, changed(G3, uid, "second"));

        JsonNode release = admin(post(HELD_ROUTE + "/release").contentType(MediaType.APPLICATION_JSON)
            .content("{\"uids\": [\"" + uid + "\"]}"));

        assertThat(release.path("superseded")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(lockVersion(uid)).as("never applied").isZero();
        assertThat(held(uid)).containsEntry("state", "SUPERSEDED");

        JsonNode answer = upload(G3, FIELD_3, changed(G3, uid, "third"));

        assertThat(answer.path("updated")).extracting(JsonNode::asText).containsExactly(uid);
        assertThat(answer.path("failed").size()).isZero();
        assertThat(lockVersion(uid)).isZero();
        assertThat(held(uid)).containsEntry("state", "HELD").containsEntry("name", "third")
            .containsEntry("decided_by", null);
    }

    // ---------------------------------------------------------------- fixture

    private static Item first(Group group, String uid) {
        return changed(group, uid, "first");
    }

    /** Field3's record on team three's assignment, where field3 may add and not edit. */
    private static Item changed(Group group, String uid, String name) {
        return item(group, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T3_V3, ordinary(group, uid, name, "r1", "s1", 1));
    }

    private JsonNode upload(Group group, String login, Item... items) throws Exception {
        MockHttpServletRequestBuilder request = post(group.route())
            .contentType(MediaType.APPLICATION_JSON)
            .header("Authorization", "Bearer " + A2Tokens.token(jwtKey, login))
            .content(json.writeValueAsString(A2Payloads.body(items)));
        group.headers().forEach(request::header);
        MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode admin(MockHttpServletRequestBuilder request) throws Exception {
        MockHttpServletResponse response = mvc.perform(
            request.header("Authorization", "Bearer " + A2Tokens.token(jwtKey, ADMIN))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    private Long lockVersion(String uid) {
        return jdbc.queryForObject("SELECT lock_version FROM data_submission WHERE uid = :uid", Map.of("uid", uid),
            Long.class);
    }

    private String document(String uid) {
        return jdbc.queryForObject("SELECT form_data::text FROM data_submission WHERE uid = :uid", Map.of("uid", uid),
            String.class);
    }

    private String name(String uid) {
        return jdbc.queryForObject("SELECT form_data -> 'main' ->> 'a2_name' FROM data_submission WHERE uid = :uid",
            Map.of("uid", uid), String.class);
    }

    private Integer revisions(String uid) {
        return jdbc.queryForObject("""
            SELECT count(*) FROM journal.submission_revision r JOIN data_submission s ON s.id = r.submission_id
            WHERE s.uid = :uid""", Map.of("uid", uid), Integer.class);
    }

    private Integer outboxRows(String uid) {
        return jdbc.queryForObject("SELECT count(*) FROM outbox WHERE submission_uid = :uid", Map.of("uid", uid),
            Integer.class);
    }

    /** The held row of the uid, with the name its stored copy carries, or null when none is kept. */
    private Map<String, Object> held(String uid) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT reason, state, submitted_by_user_id, assignment_uid, form_uid, decided_by,
                   payload -> 'formData' -> 'main' ->> 'a2_name' AS name
            FROM held_submission WHERE uid = :uid""", Map.of("uid", uid));
        return rows.isEmpty() ? null : rows.get(0);
    }
}
