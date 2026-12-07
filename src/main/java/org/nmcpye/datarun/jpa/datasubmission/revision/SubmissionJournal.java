package org.nmcpye.datarun.jpa.datasubmission.revision;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The journal's API: the one way the rest of the system reads submissions' accepted state and history, and records a
 * change ({@code docs/features/submissions/README.md}, the journal's shape). It returns typed values keyed by ids,
 * never the stored columns, keys or uids; the only stored JSON a caller receives is the values, as a {@link Document}.
 *
 * <p><b>Accepted state only.</b> Every read returns items of type {@code REVISION}, the accepted revisions: a later
 * image may append items of other types (holds, phone copies kept aside), and this one reads past them. A submission's
 * current state is its newest accepted revision, its head.</p>
 *
 * <p><b>Both shapes, item by item.</b> Each item names its own payload schema. Schema 0 is today's columns, whose
 * state names the form version and the placement by the uids phones send: the journal turns them into ids in its own
 * statements, a bounded transition that R2 removes by converting every item once. Schema 1 is the payload and detail
 * documents, by id, which R1 writes.</p>
 *
 * <p>Read-only reads open no transaction of their own, so they read in the caller's.</p>
 */
@Component
public class SubmissionJournal {

    private final ItemReader items;
    private final RowChangeRecorder rowChanges;

    /** The journal, read and written through this template, in its caller's transaction. */
    public SubmissionJournal(NamedParameterJdbcTemplate jdbc) {
        this.items = new ItemReader(jdbc);
        this.rowChanges = new RowChangeRecorder(jdbc);
    }

    // ================================================================================================================
    // The API's types
    // ================================================================================================================

    /** Which action made an item: the intent, as stored. */
    public enum Command {
        /** A phone upload on the versioned route. */
        UPLOAD,
        /** An upload on the legacy route (apps before 6.0.2, API callers). */
        LEGACY_UPLOAD,
        /** An admin's release of a held upload, for its uploader. */
        HELD_RELEASE,
        /** An admin's delete. */
        ADMIN_DELETE,
        /** Submission review's edit: an ordered list of edit operations, with a reason. Not written yet. */
        EDIT,
        /** A move of the whole submission to another assignment of its activity. Not written yet. */
        MOVE,
        /** A split: rows taken into a new submission. Not written yet. */
        SPLIT,
        /** A delete through submission review, with a reason. Not written yet. */
        DELETE,
        /** A restore of a deleted submission. Not written yet. */
        RESTORE,
        /** An accepted conflict: the uploader's phone copy made the state, by the resolver on their behalf. */
        CONFLICT_ACCEPT,
        /** The baseline when the journal started, recorded by Liquibase. */
        MIGRATION,
        /** The state a rolled-back release left unrecorded, recorded by Liquibase. */
        GAP_REPAIR;

        /** Whether it is a system command that records a baseline: a state reached outside the journal. */
        public boolean recordsABaseline() {
            return this == MIGRATION || this == GAP_REPAIR;
        }

        /**
         * Whether it is a change the server makes on the state it holds, with no upload behind it: such an item was
         * entered when the state before it was.
         */
        public boolean isServerSide() {
            return SERVER_SIDE.contains(this);
        }
    }

    /** The commands of {@link Command#isServerSide()}. */
    static final Set<Command> SERVER_SIDE =
        Set.of(Command.ADMIN_DELETE, Command.EDIT, Command.MOVE, Command.SPLIT, Command.DELETE, Command.RESTORE);

    /** What a revision did: derived from consecutive accepted states, never read from a stored column. */
    public enum Kind {
        /** The first accepted revision of the submission. */
        CREATE,
        /** A later revision that left {@code deleted} as it was. */
        UPDATE,
        /** A revision that deleted a live submission. */
        DELETE,
        /** A revision that made a deleted submission live again. */
        RESTORE,
        /** A state recorded by a system command ({@link Command#recordsABaseline()}). */
        BASELINE
    }

    /** The phone's progress of the work, as an upload sends it. */
    public enum ProgressStatus {
        PLANNED, IN_PROGRESS, DONE, RESCHEDULED, MERGED, REASSIGNED, CANCELLED
    }

    /**
     * Who made an item and why.
     *
     * @param actorUserId      the id ({@code app_user.id}) of the user who acted, or null for a system command
     * @param onBehalfOfUserId the uploader an admin or resolver acted for (a held release, a conflict's accept), or null
     * @param reason           the person's own words, or null
     */
    public record Attribution(String actorUserId, String onBehalfOfUserId, String reason) {
    }

    /**
     * A submission's values, as stored: the database's own text, so a reader parses every number exactly.
     *
     * @param format the format the text is in
     */
    public record Document(Format format, String text) {

        /** The values' format. */
        public enum Format {
            /** The document a phone sends: values nested by section and keyed by element name. */
            PHONE,
            /** DataRun's own format, from step C. */
            CANONICAL
        }
    }

    /** What a submission is about, by type and id. */
    public record Subject(Type type, String id) {

        /** A subject's type: the table its id names a row of. */
        public enum Type {
            /** An org unit ({@code public.org_unit}), also the place: every subject today. */
            ORG_UNIT
        }
    }

    /**
     * When the form was filled on the phone: the times the upload that made the item carried, as received. A
     * server-side change carries the previous state's; an item whose upload's own times were never recorded has
     * {@link #NONE}.
     */
    public record Entered(OffsetDateTime start, OffsetDateTime end) {

        /** No times known. */
        public static final Entered NONE = new Entered(null, null);
    }

    /**
     * A submission's state at one accepted revision.
     *
     * @param formVersionId  the form version that types the values, or null when the stored one names none
     * @param subject        what it is about, or null when the stored one names none
     * @param activityId     its activity, or null when the stored one names none
     * @param assignmentId   the assignment the work was done under, or null when there is none or it names none
     * @param progressStatus the phone's progress, or null when there is none
     * @param deleted        whether the submission is deleted at this revision
     * @param entered        when it was entered
     * @param document       its values, or null when the state holds none
     */
    public record State(
        String formVersionId,
        Subject subject,
        String activityId,
        String assignmentId,
        ProgressStatus progressStatus,
        boolean deleted,
        Entered entered,
        Document document) {
    }

    /**
     * The facts fixed when a submission was created, from its identity record.
     *
     * @param serialNumber the serial number the database assigned it
     * @param formId       its form, or null when the stored one names none
     * @param created      when it was stored
     * @param creatorId    the user who first sent it, or null when none is stored
     */
    public record Identity(Long serialNumber, String formId, OffsetDateTime created, String creatorId) {
    }

    /**
     * A submission's head: its newest accepted revision.
     *
     * @param version   the head's version, which is the submission's version (its {@code ETag})
     * @param changedAt when the head's state was reached: the item's recorded time, or for a baseline the time the state
     *                  it recorded was reached, where known
     */
    public record Head(long version, OffsetDateTime changedAt, Command command, Attribution attribution, State state) {
    }

    /** An accepted submission: its identity and its head. */
    public record Submission(String id, Identity identity, Head head) {
    }

    /**
     * One accepted revision.
     *
     * @param recordedAt the database's transaction time when it was recorded
     */
    public record Revision(
        long version,
        Command command,
        Kind kind,
        OffsetDateTime recordedAt,
        Attribution attribution,
        State state) {
    }

    // ================================================================================================================
    // Reads
    // ================================================================================================================

    /** The submission with this id, or empty when none is stored or its journal holds no accepted revision. */
    public Optional<Submission> submission(String id) {
        List<Submission> found = submissions(Set.of(id));
        return found.isEmpty() ? Optional.empty() : Optional.of(found.get(0));
    }

    /**
     * These submissions, in no particular order: each one's head is found by one backward probe of the journal's
     * primary key. One not stored, or without an accepted revision, is left out.
     */
    public List<Submission> submissions(Collection<String> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return items.heads(Set.copyOf(ids)).stream().map(ItemShapes::submission).toList();
    }

    /**
     * The submission an installed phone names by this uid, or empty. The uid is the phones' alias, kept on the
     * identity record for matching re-sends: only the edges that receive it may ask (an architecture rule names
     * them), and nothing this returns carries it.
     */
    public Optional<Submission> submissionByClientUid(String clientUid) {
        return items.idOfClientUid(clientUid).flatMap(this::submission);
    }

    /** The versions of these submissions' heads; one without an accepted revision has no entry. */
    public Map<String, Long> versions(Collection<String> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return items.headVersions(Set.copyOf(ids));
    }

    /** The submission's accepted revisions, oldest first; empty when it has none. */
    public List<Revision> revisions(String id) {
        return ItemShapes.revisions(items.stream(id));
    }

    /** The submission's accepted revision at this version, or empty when it has none there. */
    public Optional<Revision> revision(String id, long version) {
        return revisions(id).stream().filter(revision -> revision.version() == version).findFirst();
    }

    // ================================================================================================================
    // Named queries
    // ================================================================================================================

    /**
     * Whether any submission was ever made under the assignment: an item of any submission, at any of its versions,
     * names it, whether the submission is live or deleted now and wherever it has moved since. The assignment guard's
     * question (E1124): once used, an assignment keeps its team, org unit and activity, so that its history stays true
     * of the work done under it. It reads the journal only, one index entry per shape; the guard asks about held uploads
     * itself. Every item counts, whatever its type: work a later image records under the assignment keeps it used,
     * the safe answer for an image that falls back.
     *
     * @param assignmentId the assignment's id; one that names no assignment has none
     */
    public boolean assignmentUsed(String assignmentId) {
        return items.assignmentUsed(assignmentId);
    }

    // ================================================================================================================
    // Records
    // ================================================================================================================

    /**
     * Records that the submission's row reached {@code version} by this command: the row's state copied as an
     * accepted revision of today's shape, in the transaction of the change, which it requires. Transitional: the write
     * path still writes the row first, so the journal copies it; R1 appends from the command instead and removes this.
     *
     * @param version         its version after the change, which the stored row must have
     * @param previousVersion its version before the change; null when it was created
     * @throws IllegalStateException when the stored row is not at {@code version}: the change was not flushed, or
     *                               something else wrote the row
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordRowChange(String id, long version, Long previousVersion, Command command,
                                Attribution attribution) {
        rowChanges.record(id, version, previousVersion, command, attribution);
    }
}
