package org.nmcpye.datarun.jpa.datasubmission.command;

import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Attribution;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Command;

import java.util.Objects;

/**
 * What the command handler names for each change it makes: the command, and who made it and why. The persistence
 * layer records it with every change the command makes ({@code SubmissionJournal.recordRowChange}). Which command names
 * whom is the command handler's rule, kept here: a release or an accept, and only those, names the uploader it acts
 * for, and a system command is never the write path's.
 *
 * @param command     the command
 * @param attribution the user who performed it (the uploader, or for a release or a delete, the admin), the uploader a
 *                    release or an accept acts for, and the admin's note on a release, if any
 */
public record RevisionContext(Command command, Attribution attribution) {

    public RevisionContext {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(attribution, "attribution");
        Objects.requireNonNull(attribution.actorUserId(), "actorUserId");
        if (command.recordsABaseline()) {
            throw new IllegalArgumentException("A system command is recorded by Liquibase, never by the write path");
        }
        boolean actsForUploader = command == Command.HELD_RELEASE || command == Command.CONFLICT_ACCEPT;
        if (actsForUploader != (attribution.onBehalfOfUserId() != null)) {
            throw new IllegalArgumentException(
                "A release or an accept, and only those, names the uploader it acts for");
        }
    }

    /**
     * The uploader whose copy this command applies: the actor of an upload, the user a release or an accept acts for.
     * A submission the command creates is credited to them ({@code data_submission.created_by_user_id}).
     *
     * @return the uploader's durable id, or null for a command that applies no uploader's copy
     */
    public String uploaderUserId() {
        return switch (command) {
            case UPLOAD, LEGACY_UPLOAD -> attribution.actorUserId();
            case HELD_RELEASE, CONFLICT_ACCEPT -> attribution.onBehalfOfUserId();
            default -> null;
        };
    }

    /** A phone upload on the versioned route, by its uploader. */
    public static RevisionContext upload(String uploaderId) {
        return new RevisionContext(Command.UPLOAD, new Attribution(uploaderId, null, null));
    }

    /** An upload on the legacy route, by its uploader. */
    public static RevisionContext legacyUpload(String uploaderId) {
        return new RevisionContext(Command.LEGACY_UPLOAD, new Attribution(uploaderId, null, null));
    }

    /** An admin's release of a held upload, for the user who uploaded it, with the admin's note. */
    public static RevisionContext heldRelease(String adminId, String uploaderId, String note) {
        return new RevisionContext(Command.HELD_RELEASE, new Attribution(adminId, uploaderId, note));
    }

    /** An admin's delete. */
    public static RevisionContext adminDelete(String adminId) {
        return new RevisionContext(Command.ADMIN_DELETE, new Attribution(adminId, null, null));
    }
}
