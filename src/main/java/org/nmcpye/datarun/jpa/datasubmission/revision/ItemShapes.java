package org.nmcpye.datarun.jpa.datasubmission.revision;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import org.nmcpye.datarun.jpa.datasubmission.revision.ItemReader.StoredIdentity;
import org.nmcpye.datarun.jpa.datasubmission.revision.ItemReader.StoredItem;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Attribution;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Command;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Document;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Head;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Identity;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.ProgressStatus;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Revision;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.State;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Subject;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Submission;
import org.nmcpye.datarun.utils.StoredJson;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Types the journal's items, whatever their payload schema: one reading of each shape. Pure: it reads only the stored
 * items it is given.
 *
 * <ul>
 *   <li><b>Schema 0</b>, today's columns: the state from {@code form_data} and {@code metadata}, its uids already
 *       turned into ids by {@link ItemReader}, its progress status mapped from the legacy value it stores
 *       ({@link #legacyProgressStatus}); the reason from its column; for a baseline, the time its state was reached
 *       from the metadata's {@code last_modified_date}.</li>
 *   <li><b>Schema 1</b>, the payload and detail documents, by id (README, the journal's shape).</li>
 * </ul>
 */
final class ItemShapes {

    private ItemShapes() {
    }

    /** A submission at its head. */
    static Submission submission(StoredItem head) {
        StoredIdentity stored = head.identity();
        Identity identity = new Identity(stored.formId(), stored.created(), stored.creatorId());
        return new Submission(stored.submissionId(), identity, new Head(head.version(), changedAt(head),
            attribution(head), state(head)));
    }

    /** A stream's accepted revisions, oldest first. */
    static List<Revision> revisions(List<StoredItem> stream) {
        List<Revision> revisions = new ArrayList<>(stream.size());
        for (StoredItem item : stream) {
            revisions.add(new Revision(item.version(), command(item), item.recordedAt(), attribution(item),
                state(item)));
        }
        return revisions;
    }

    private static State state(StoredItem item) {
        return switch (item.payloadSchema()) {
            case 0 -> new State(item.formVersionId(),
                item.orgUnitId() == null ? null : new Subject(Subject.Type.ORG_UNIT, item.orgUnitId()),
                item.activityId(), item.assignmentId(), legacyProgressStatus(item.progressStatus()), item.deleted(),
                document(item.formData()));
            case 1 -> {
                JsonNode payload = payload(item);
                JsonNode subject = payload.path("subject");
                yield new State(text(payload, "formVersionId"),
                    text(subject, "id") == null ? null
                        : new Subject(Subject.Type.valueOf(text(subject, "type")), text(subject, "id")),
                    text(payload, "activityId"), text(payload, "assignmentId"),
                    progressStatus(text(payload, "progressStatus")), payload.path("deleted").asBoolean(false),
                    document(item.payloadDocument()));
            }
            default -> throw new IllegalStateException("Submission " + item.identity().submissionId() + " revision "
                + item.version() + " has payload schema " + item.payloadSchema() + ", unknown to this release");
        };
    }

    private static Attribution attribution(StoredItem item) {
        String reason = item.payloadSchema() == 0 ? item.reason() : text(detail(item), "reason");
        return new Attribution(item.actorUserId(), item.onBehalfOfUserId(), reason);
    }

    /** When the item's state was reached: for a baseline, the time it recorded, where known. */
    private static OffsetDateTime changedAt(StoredItem item) {
        if (!command(item).recordsABaseline()) {
            return item.recordedAt();
        }
        OffsetDateTime reached = item.payloadSchema() == 0 ? item.stateReachedAt()
            : time(text(detail(item), "stateReachedAt"));
        return reached != null ? reached : item.recordedAt();
    }

    private static Command command(StoredItem item) {
        return Command.valueOf(item.command());
    }

    private static Document document(String text) {
        return text == null ? null : new Document(Document.Format.PHONE, text);
    }

    /**
     * The progress status a schema-0 item stores: the row's {@code status}, which JPA writes as the name of the legacy
     * {@code FlowStatus} the upload sent. Mapped value by value, never by name, so that every legacy value is mapped on
     * purpose: one added without its progress status fails {@code ItemShapesTest}, not every read of a submission that
     * stores it.
     */
    static ProgressStatus legacyProgressStatus(String stored) {
        if (stored == null) {
            return null;
        }
        return switch (stored) {
            case "PLANNED" -> ProgressStatus.PLANNED;
            case "IN_PROGRESS" -> ProgressStatus.IN_PROGRESS;
            case "DONE" -> ProgressStatus.DONE;
            case "RESCHEDULED" -> ProgressStatus.RESCHEDULED;
            case "MERGED" -> ProgressStatus.MERGED;
            case "REASSIGNED" -> ProgressStatus.REASSIGNED;
            case "CANCELLED" -> ProgressStatus.CANCELLED;
            default -> throw new IllegalStateException("An item stores an unknown progress status: " + stored);
        };
    }

    /** The progress status a schema-1 payload stores: the journal's own value, written by its name. */
    private static ProgressStatus progressStatus(String stored) {
        if (stored == null) {
            return null;
        }
        try {
            return ProgressStatus.valueOf(stored);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("An item stores an unknown progress status: " + stored);
        }
    }

    private static JsonNode payload(StoredItem item) {
        return item.payload() == null ? json("{}") : json(item.payload());
    }

    private static JsonNode detail(StoredItem item) {
        return item.detail() == null ? json("{}") : json(item.detail());
    }

    private static JsonNode json(String text) {
        try {
            return StoredJson.parse(text);
        } catch (JsonProcessingException e) {
            // the columns are jsonb, which always print as JSON; StoredJson's message names only the kind of failure
            throw new IllegalStateException("An item's document is not readable JSON: " + e.getOriginalMessage());
        }
    }

    private static OffsetDateTime time(String text) {
        return text == null ? null : OffsetDateTime.parse(text);
    }

    private static String text(JsonNode node, String key) {
        JsonNode value = node == null ? null : node.get(key);
        return value == null || value.isNull() ? null : value.asText();
    }
}
