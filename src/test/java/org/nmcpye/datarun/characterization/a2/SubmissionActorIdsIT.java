package org.nmcpye.datarun.characterization.a2;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.BULK_LEGACY;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G0;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.Group.G3;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.NODES;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.item;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.ordinary;
import static org.nmcpye.datarun.characterization.a2.A2Payloads.uid;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ADMIN;
import static org.nmcpye.datarun.characterization.a2.A2Seed.ASSIGN_T1_V1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_1;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FIELD_2;
import static org.nmcpye.datarun.characterization.a2.A2Seed.FORM_A;
import static org.nmcpye.datarun.characterization.a2.A2Seed.version;

/**
 * Who a submission is credited to, by id, through the real routes and the production filter chain: the uploader on
 * either upload route, the original uploader when an admin releases a held upload, and never a value a request body
 * names. v1 payloads carry no id, either way. Not a golden: the A2 seed and routes, with values invented.
 */
class SubmissionActorIdsIT extends A2GoldenSupport {

    private static final String RELEASE = "/api/v1/admin/heldSubmissions/release";
    /** A2Seed's ids for its users; the admin is the one Liquibase loads. */
    private static final String FIELD_1_ID = "a2-user-field1";
    private static final String FIELD_2_ID = "a2-user-field2";
    private static final String ADMIN_ID = "1";

    private Map<String, Object> stored(String uid) {
        return jdbc.queryForMap("SELECT created_by, created_by_user_id FROM data_submission WHERE uid = :uid",
            Map.of("uid", uid));
    }

    @Test
    void aNewSubmissionIsCreditedToItsUploaderOnEitherRouteWhateverItsBodySays() {
        String versioned = uid("idsVers");
        String legacy = uid("idsLegc");
        ArrayNode legacyBody = A2Payloads.body(item(G0, legacy, FORM_A, version("FORM_A.v1"), ASSIGN_T1_V1,
            ordinary(G0, legacy, "legacy", "item one", "sub one", 1)));
        ((ObjectNode) legacyBody.get(0)).put("createdByUserId", FIELD_1_ID);

        Scenario scenario = scenario("IDS-CREATE", "a new submission, on each route")
            .upload("an upload on the versioned route", G3, FIELD_1, item(G3, versioned, FORM_A, version("FORM_A.v1"),
                ASSIGN_T1_V1, ordinary(G3, versioned, "versioned", "item one", "sub one", 1)))
            .call("a legacy upload whose body names another user", "POST", BULK_LEGACY, FIELD_2, legacyBody);

        assertThat(scenario.lastStatus()).isEqualTo(200);
        assertThat(scenario.lastBody().path("created").toString()).contains(legacy);
        assertThat(stored(versioned)).containsEntry("created_by", FIELD_1).containsEntry("created_by_user_id", FIELD_1_ID);
        assertThat(stored(legacy)).as("the uploader, not the id the body names")
            .containsEntry("created_by", FIELD_2).containsEntry("created_by_user_id", FIELD_2_ID);
    }

    /**
     * v1 serializes the entity (the G0 pull answers no submission, A2 R1): its reader sees the creator's login as
     * before, and no id.
     */
    @Test
    void noV1PayloadCarriesTheCreatorsId() {
        String uid = uid("idsRead");
        Scenario scenario = scenario("IDS-READ", "a v1 read of a submission")
            .upload("an upload", G3, FIELD_1, item(G3, uid, FORM_A, version("FORM_A.v1"), ASSIGN_T1_V1,
                ordinary(G3, uid, "read", "item one", "sub one", 1)))
            .call("the admin reads it by uid", "GET", "/api/v1/dataSubmission/" + uid, ADMIN, null);
        JsonNode read = scenario.lastBody();

        assertThat(scenario.lastStatus()).isEqualTo(200);
        assertThat(read.path("uid").asText()).isEqualTo(uid);
        assertThat(read.path("createdBy").asText()).isEqualTo(FIELD_1);
        assertThat(fieldNames(read)).doesNotContain("createdByUserId");
        assertThat(stored(uid)).containsEntry("created_by_user_id", FIELD_1_ID);
    }

    @Test
    void aReleasedSubmissionIsCreditedToItsOriginalUploaderNotTheAdmin() {
        String uid = uid("idsRels");
        ObjectNode release = NODES.objectNode();
        release.set("uids", NODES.arrayNode().add(uid));

        scenario("IDS-RELEASE", "a held upload, released")
            .goLive("campaign", null, null, "2099-01-01T00:00:00Z")
            .upload("held before the go-live", G3, FIELD_1, item(G3, uid, FORM_A, version("FORM_A.v1"),
                ASSIGN_T1_V1, ordinary(G3, uid, "held", "item one", "sub one", 1)))
            .call("the admin releases it", "POST", RELEASE, ADMIN, release);

        assertThat(stored(uid)).containsEntry("created_by", FIELD_1).containsEntry("created_by_user_id", FIELD_1_ID);
        assertThat(heldUsers(uid)).containsEntry("state", "RELEASED")
            .containsEntry("submitted_by_user_id", FIELD_1_ID).containsEntry("decided_by_user_id", ADMIN_ID);
        assertThat(jdbc.queryForMap("""
                SELECT r.actor_user_id, r.on_behalf_of_user_id FROM journal.submission_revision r
                JOIN data_submission s ON s.id = r.submission_id WHERE s.uid = :uid""", Map.of("uid", uid)))
            .as("the journal names the admin as the actor, for the uploader")
            .containsEntry("actor_user_id", ADMIN_ID).containsEntry("on_behalf_of_user_id", FIELD_1_ID);
    }

    /** A held upload keeps its uploader by id beside the login, refreshed by a re-send; a decision, the admin's. */
    @Test
    void aHeldUploadNamesItsUploaderAndItsDeciderById() {
        String uid = uid("idsHeld");
        ObjectNode discard = NODES.objectNode();
        discard.set("uids", NODES.arrayNode().add(uid));
        Scenario scenario = scenario("IDS-HELD", "a held upload, sent again by a teammate, then discarded")
            .goLive("campaign", null, null, "2099-01-01T00:00:00Z")
            .upload("held before the go-live", G3, FIELD_1, item(G3, uid, FORM_A, version("FORM_A.v1"),
                ASSIGN_T1_V1, ordinary(G3, uid, "held", "item one", "sub one", 1)));
        Map<String, Object> held = heldUsers(uid);
        scenario.upload("sent again from a teammate's phone", G3, FIELD_2, item(G3, uid, FORM_A, version("FORM_A.v1"),
                ASSIGN_T1_V1, ordinary(G3, uid, "again", "item one", "sub one", 1)))
            .call("the admin discards it", "POST", "/api/v1/admin/heldSubmissions/discard", ADMIN, discard);

        assertThat(held).containsEntry("submitted_by", FIELD_1).containsEntry("submitted_by_user_id", FIELD_1_ID)
            .containsEntry("decided_by", null).containsEntry("decided_by_user_id", null);
        assertThat(heldUsers(uid)).containsEntry("state", "DISCARDED")
            .containsEntry("submitted_by", FIELD_2).containsEntry("submitted_by_user_id", FIELD_2_ID)
            .containsEntry("decided_by", ADMIN).containsEntry("decided_by_user_id", ADMIN_ID);
    }

    private Map<String, Object> heldUsers(String uid) {
        return jdbc.queryForMap("""
                SELECT state, submitted_by, submitted_by_user_id, decided_by, decided_by_user_id
                FROM held_submission WHERE uid = :uid""", Map.of("uid", uid));
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
