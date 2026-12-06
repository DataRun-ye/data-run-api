package org.nmcpye.datarun.jpa.datasubmission.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.nmcpye.datarun.common.enumeration.FlowStatus;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionHeadReader;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

/**
 * Reads a submission's current state for the old readers, in the terms {@code data_submission} stores it in: the state
 * from its head in the journal ({@link SubmissionHeadReader}), with its form version and placement by uid as the head
 * stores them; and from its record ({@link SubmissionRecord}) what the head does not hold. The old readers key by the
 * phone's uid and copy uids and logins, so this adapter is old code: the journal's reader keys by id and hands on no
 * uid. Read-only, in the caller's transaction.
 *
 * <p>The record is read first, by uid, then the head by id, in two statements. Everything the record holds is fixed at
 * creation except the last modifier's login, which a write committed between the two may already have changed: the
 * reader then gets the newer login with the older state, as a reader of the row a moment later would have, and the next
 * change's own read sees both.</p>
 */
@Component
@RequiredArgsConstructor
public class CurrentSubmissionReader {

    /**
     * A submission's current state with its record, named as {@code DataSubmission} names them.
     *
     * @param formVersion the pinned form version's uid, as the head stores it ({@code template_version_uid})
     * @param assignment  the assignment's uid, as the head stores it
     * @param activity    the activity's uid, as the head stores it
     * @param team        the team's uid, as the head stores it
     * @param orgUnit     the org unit's uid, as the head stores it
     * @param status      the progress status the head stores, or {@code null}
     * @param deleted     whether the submission is deleted at its head
     * @param version     the head's version
     * @param formData    the head's document, parsed as Hibernate parses the entity's {@code form_data}; {@code null}
     *                    when the head holds none
     */
    public record CurrentSubmission(
        String id,
        String uid,
        Long serialNumber,
        String form,
        String formVersion,
        String assignment,
        String activity,
        String team,
        String orgUnit,
        FlowStatus status,
        boolean deleted,
        long version,
        JsonNode formData,
        String createdBy,
        Instant createdDate,
        Instant startEntryTime,
        String lastModifiedBy) {
    }

    private final DataSubmissionRepository submissions;
    private final SubmissionHeadReader heads;
    private final ObjectMapper objectMapper;

    /**
     * The current state of the submission with this uid, or empty when none is stored.
     *
     * @throws IllegalStateException when the submission is stored and the journal holds no revision of it: every write
     *                               appends one, so only SQL outside the application leaves such a submission
     */
    public Optional<CurrentSubmission> byUid(String uid) {
        return submissions.findRecordByUid(uid).map(record -> {
            SubmissionHeadReader.Head head = heads.head(record.id()).orElseThrow(() -> new IllegalStateException(
                "Submission " + record.id() + " is stored without a revision in the journal"));
            JsonNode state = head.metadata();
            String status = text(state, "status");
            return new CurrentSubmission(record.id(), record.uid(), record.serialNumber(), record.form(),
                text(state, "template_version_uid"), text(state, "assignment_uid"), text(state, "activity_uid"),
                text(state, "team_uid"), text(state, "org_unit_uid"),
                status == null ? null : FlowStatus.valueOf(status), head.deleted(), head.version(),
                document(head), record.createdBy(), record.createdDate(), record.startEntryTime(),
                record.lastModifiedBy());
        });
    }

    /**
     * The document as the entity holds it: Hibernate reads a {@code jsonb} column's text with Jackson's
     * {@code readValue(text, JsonNode)} on a mapper whose tree reading this one shares (decimals as doubles).
     */
    private JsonNode document(SubmissionHeadReader.Head head) {
        if (head.document() == null) {
            return null;
        }
        try {
            return objectMapper.readValue(head.document(), JsonNode.class);
        } catch (JsonProcessingException e) {
            // the column is jsonb, which always prints as JSON; the message is the kind of failure, never the text
            throw new IllegalStateException("Submission " + head.submissionId() + " has a document that is not JSON: "
                + e.getClass().getSimpleName());
        }
    }

    private static String text(JsonNode state, String key) {
        JsonNode value = state.get(key);
        return value == null || value.isNull() ? null : value.asText();
    }
}
