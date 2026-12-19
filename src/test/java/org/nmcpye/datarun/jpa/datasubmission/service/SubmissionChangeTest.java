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
 * The write side's two questions: "would the save write?", which the save follows field by field
 * ({@link DefaultDataSubmissionServiceTest} pins the save itself), and "did the person change the record's content?",
 * which the refusal of a change without edit asks. Here the answers a caller can rely on.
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
    void applySetsExactlyWhatSaveWritesCompares() {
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

    // ------------------------------------------- did the person change the record's content?

    @Test
    void anIdenticalCopyLeavesTheContentUnchanged() {
        assertThat(SubmissionChange.changesContent(stored(), copy())).isFalse();
    }

    /**
     * The two questions part where the server fills something in: the save writes, the person changed nothing. A
     * re-send after the village was renamed (the labels the save refreshes, and the context an admin's change of the
     * assignment would bring), a copy whose rows' structure keys differ, and an app 5.x copy whose rows carry none.
     */
    @Test
    void whatTheServerFillsInIsNotContentThoughTheSaveWritesIt() {
        DataSubmission renamed = copy();
        renamed.setOrgUnitName("village one renamed");
        renamed.setOrgUnitCode("OU-1b");
        renamed.setTeamCode("TEAM-1b");
        DataSubmission otherContext = copy();
        otherContext.setTeam("team0000002");
        otherContext.setOrgUnit("orgUnit0002");
        otherContext.setActivity("activity002");
        DataSubmission otherRowKeys = copy();
        otherRowKeys.setFormData(document("""
            {"main": {"name": "first", "rows": [{"_id": "row7", "_index": 7, "_parentId": "other",
              "_submissionUid": "other", "item": 3}]}}"""));
        DataSubmission rowsWithoutIds = copy();
        rowsWithoutIds.setFormData(document("{\"main\": {\"name\": \"first\", \"rows\": [{\"item\": 3}]}}"));

        for (DataSubmission same : new DataSubmission[] {renamed, otherContext, otherRowKeys, rowsWithoutIds}) {
            assertThat(SubmissionChange.saveWrites(stored(), same)).as("the save writes").isTrue();
            assertThat(SubmissionChange.changesContent(stored(), same)).as("the content is unchanged").isFalse();
        }
    }

    /** Rows' structure keys are left out of rows only, at any depth; anywhere else a key so named is a value. */
    @Test
    void rowsStructureKeysAreLeftOutOfRowsOnly() {
        DataSubmission nested = stored();
        nested.setFormData(document("""
            {"main": {"rows": [{"_id": "row1", "item": 3, "subrows": [{"_id": "sub1", "_parentId": "row1", "s": 1}]}]}}
            """));
        DataSubmission nestedRenumbered = copy();
        nestedRenumbered.setFormData(document("""
            {"main": {"rows": [{"_id": "row9", "item": 3, "subrows": [{"_id": "sub9", "_parentId": "row9", "s": 1}]}]}}
            """));
        DataSubmission outsideARow = stored();
        outsideARow.setFormData(document("{\"main\": {\"_id\": \"one\"}}"));
        DataSubmission otherOutsideARow = copy();
        otherOutsideARow.setFormData(document("{\"main\": {\"_id\": \"two\"}}"));

        assertThat(SubmissionChange.changesContent(nested, nestedRenumbered)).as("a nested row's keys").isFalse();
        assertThat(SubmissionChange.changesContent(outsideARow, otherOutsideARow)).as("outside a row").isTrue();
    }

    /** A number is its value, whatever its spelling; the keys of an object in any order. */
    @Test
    void aNumberIsItsValueAndKeysAreASet() {
        DataSubmission otherSpelling = copy();
        otherSpelling.setFormData(document(
            "{\"main\": {\"name\": \"first\", \"rows\": [{\"_id\": \"row1\", \"_index\": 1, \"item\": 3.0}]}}"));
        DataSubmission otherKeyOrder = copy();
        otherKeyOrder.setFormData(document(
            "{\"main\": {\"rows\": [{\"item\": 3, \"_index\": 1, \"_id\": \"row1\"}], \"name\": \"first\"}}"));
        DataSubmission otherNumber = copy();
        otherNumber.setFormData(document(
            "{\"main\": {\"name\": \"first\", \"rows\": [{\"_id\": \"row1\", \"_index\": 1, \"item\": 4}]}}"));
        DataSubmission aText = copy();
        aText.setFormData(document(
            "{\"main\": {\"name\": \"first\", \"rows\": [{\"_id\": \"row1\", \"_index\": 1, \"item\": \"3\"}]}}"));

        assertThat(SubmissionChange.changesContent(stored(), otherSpelling)).as("3.0 for 3").isFalse();
        assertThat(SubmissionChange.changesContent(stored(), otherKeyOrder)).as("key order").isFalse();
        assertThat(SubmissionChange.changesContent(stored(), otherNumber)).as("4 for 3").isTrue();
        assertThat(SubmissionChange.changesContent(stored(), aText)).as("\"3\" for 3").isTrue();
    }

    /**
     * Every value entered counts: in the record, in a row, a key added, a row removed, a JSON null for a missing key.
     */
    @Test
    void everyValueEnteredIsContent() {
        String row = "{\"_id\": \"row1\", \"_index\": 1, \"item\": 3}";
        String[] changed = {
            "{\"main\": {\"name\": \"other\", \"rows\": [" + row + "]}}",
            "{\"main\": {\"name\": \"first\", \"rows\": [{\"_id\": \"row1\", \"_index\": 1, \"item\": 5}]}}",
            "{\"main\": {\"name\": \"first\", \"extra\": 1, \"rows\": [" + row + "]}}",
            "{\"main\": {\"name\": \"first\", \"rows\": []}}",
            "{\"main\": {\"name\": \"first\", \"note\": null, \"rows\": [" + row + "]}}",
        };
        for (String text : changed) {
            DataSubmission copy = copy();
            copy.setFormData(document(text));
            assertThat(SubmissionChange.changesContent(stored(), copy)).as(text).isTrue();
        }
    }

    @Test
    void theAssignmentAndTheStatusAreContent() {
        DataSubmission moved = copy();
        moved.setAssignment("assignment2");
        DataSubmission done = copy();
        done.setStatus(FlowStatus.DONE);

        assertThat(SubmissionChange.changesContent(stored(), moved)).as("the assignment").isTrue();
        assertThat(SubmissionChange.changesContent(stored(), done)).as("the status").isTrue();
    }

    /** The save never undeletes: a copy that does not delete leaves a deleted record's flag alone; its values count. */
    @Test
    void theDeletedFlagOfACopyThatDoesNotDeleteIsNotContent() {
        DataSubmission deleted = stored();
        deleted.setDeleted(true);
        DataSubmission changed = copy();
        changed.setFormData(document("{\"main\": {\"name\": \"other\"}}"));

        assertThat(SubmissionChange.changesContent(deleted, copy())).as("the same copy").isFalse();
        assertThat(SubmissionChange.changesContent(deleted, changed)).as("a changed copy").isTrue();
    }

    /** Deleting is the person's change, onto a record not yet deleted; its own permission decides it, not this. */
    @Test
    void deletingIsContentOnlyOntoARecordNotYetDeleted() {
        DataSubmission delete = copy();
        delete.setDeleted(true);
        DataSubmission deleted = stored();
        deleted.setDeleted(true);

        assertThat(SubmissionChange.changesContent(stored(), delete)).isTrue();
        assertThat(SubmissionChange.changesContent(deleted, delete)).isFalse();
    }

    @Test
    void whatTheSaveNeverWritesIsNotContent() {
        DataSubmission newerVersion = copy();
        newerVersion.setFormVersion("version0002");
        newerVersion.setVersion(2);
        newerVersion.setCreatedByUserId("01JOTHER000000000000000001");
        newerVersion.setFinishedEntryTime(Instant.parse("2026-12-19T10:00:00Z"));

        assertThat(SubmissionChange.changesContent(stored(), newerVersion)).isFalse();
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
