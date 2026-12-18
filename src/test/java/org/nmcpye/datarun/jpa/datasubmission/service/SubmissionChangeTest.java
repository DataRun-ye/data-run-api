package org.nmcpye.datarun.jpa.datasubmission.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.common.enumeration.FlowStatus;
import org.nmcpye.datarun.jpa.datasubmission.DataSubmission;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The write side's answer to "would the save write?", which the save follows field by field
 * ({@link DefaultDataSubmissionServiceTest} pins the save itself). Here the answers a caller can rely on.
 */
class SubmissionChangeTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void anIdenticalCopyChangesNothing() {
        assertThat(SubmissionChange.saveWrites(stored(), copy())).isFalse();
    }

    @Test
    void aCopyThatDoesNotDeleteNeverUndeletesSoOntoADeletedRecordOnlyItsFieldsCount() {
        DataSubmission deleted = stored();
        deleted.setDeleted(true);

        assertThat(SubmissionChange.saveWrites(deleted, copy())).as("the same fields").isFalse();
        DataSubmission changed = copy();
        changed.setFormData(document("{\"main\": {\"name\": \"other\"}}"));
        assertThat(SubmissionChange.saveWrites(deleted, changed)).as("another document").isTrue();
    }

    @Test
    void aDeleteChangesOnlyARecordNotYetDeleted() {
        DataSubmission delete = copy();
        delete.setDeleted(true);
        delete.setFormData(document("{\"main\": {\"name\": \"other\"}}"));

        assertThat(SubmissionChange.saveWrites(stored(), delete)).isTrue();
        DataSubmission deleted = stored();
        deleted.setDeleted(true);
        assertThat(SubmissionChange.saveWrites(deleted, delete)).as("its values are ignored").isFalse();
    }

    @Test
    void everyFieldTheSaveReplacesCounts() {
        DataSubmission moved = copy();
        moved.setAssignment("assignment2");
        DataSubmission done = copy();
        done.setStatus(FlowStatus.DONE);
        DataSubmission renamed = copy();
        renamed.setOrgUnitName("village one renamed");
        DataSubmission otherTeamCode = copy();
        otherTeamCode.setTeamCode("TEAM-2");

        assertThat(SubmissionChange.saveWrites(stored(), moved)).as("the assignment").isTrue();
        assertThat(SubmissionChange.saveWrites(stored(), done)).as("the status").isTrue();
        assertThat(SubmissionChange.saveWrites(stored(), renamed)).as("the org unit's name").isTrue();
        assertThat(SubmissionChange.saveWrites(stored(), otherTeamCode)).as("the team's code").isTrue();
    }

    /** The document is compared as stored: rows' ids and indexes, and a number's spelling, are what the save writes. */
    @Test
    void theDocumentComparesAsTheSaveWritesIt() {
        DataSubmission reindexed = copy();
        reindexed.setFormData(document(
            "{\"main\": {\"name\": \"first\", \"rows\": [{\"_id\": \"row1\", \"_index\": 2, \"item\": 3}]}}"));
        DataSubmission otherSpelling = copy();
        otherSpelling.setFormData(document(
            "{\"main\": {\"name\": \"first\", \"rows\": [{\"_id\": \"row1\", \"_index\": 1, \"item\": 3.0}]}}"));
        DataSubmission otherKeyOrder = copy();
        otherKeyOrder.setFormData(document(
            "{\"main\": {\"rows\": [{\"item\": 3, \"_index\": 1, \"_id\": \"row1\"}], \"name\": \"first\"}}"));

        assertThat(SubmissionChange.saveWrites(stored(), reindexed)).as("a row's index").isTrue();
        assertThat(SubmissionChange.saveWrites(stored(), otherSpelling)).as("3.0 for 3").isTrue();
        assertThat(SubmissionChange.saveWrites(stored(), otherKeyOrder)).as("key order").isFalse();
    }

    @Test
    void whatTheSaveNeverWritesDoesNotCount() {
        DataSubmission newerVersion = copy();
        newerVersion.setFormVersion("version0002");
        newerVersion.setVersion(2);
        newerVersion.setCreatedByUserId("01JOTHER000000000000000001");
        newerVersion.setFinishedEntryTime(Instant.parse("2026-12-19T10:00:00Z"));

        assertThat(SubmissionChange.saveWrites(stored(), newerVersion)).isFalse();
    }

    @Test
    void applySetsExactlyWhatChangesCompares() {
        DataSubmission stored = stored();
        DataSubmission changed = copy();
        changed.setFormData(document("{\"main\": {\"name\": \"other\"}}"));
        changed.setAssignment("assignment2");
        changed.setOrgUnitName("village two");

        SubmissionChange.apply(stored, changed, Instant.EPOCH);

        assertThat(SubmissionChange.saveWrites(stored, changed)).isFalse();
        assertThat(stored.getDeleted()).isFalse();
        assertThat(stored.getFormData()).isNotSameAs(changed.getFormData());
    }

    private static DataSubmission stored() {
        DataSubmission stored = copy();
        stored.setId("01JSTORED00000000000000001");
        return stored;
    }

    /** A copy as the save receives it: its context copied from its assignment, its rows' ids minted. */
    private static DataSubmission copy() {
        DataSubmission copy = new DataSubmission();
        copy.setUid("submission1");
        copy.setForm("formUid0001");
        copy.setFormVersion("version0001");
        copy.setVersion(1);
        copy.setAssignment("assignment1");
        copy.setActivity("activity001");
        copy.setTeam("team0000001");
        copy.setTeamCode("TEAM-1");
        copy.setOrgUnit("orgUnit0001");
        copy.setOrgUnitCode("OU-1");
        copy.setOrgUnitName("village one");
        copy.setStatus(FlowStatus.IN_PROGRESS);
        copy.setDeleted(false);
        copy.setFormData(document(
            "{\"main\": {\"name\": \"first\", \"rows\": [{\"_id\": \"row1\", \"_index\": 1, \"item\": 3}]}}"));
        return copy;
    }

    private static JsonNode document(String text) {
        try {
            return JSON.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }
}
