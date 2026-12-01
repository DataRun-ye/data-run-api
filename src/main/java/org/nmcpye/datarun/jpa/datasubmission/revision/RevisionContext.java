package org.nmcpye.datarun.jpa.datasubmission.revision;

import java.util.Objects;

/**
 * Who changed a submission, through which command, and why: what a revision records besides the state. The command
 * service names it for each command and the persistence layer writes it with every change the command makes.
 *
 * @param command          the command
 * @param actorUserId      the durable id ({@code app_user.id}) of the user who performed it: the uploader, or for a
 *                         release or a delete, the admin
 * @param onBehalfOfUserId for a release or an accepted conflict, the uploader the admin or resolver acts for;
 *                         otherwise null
 * @param reason           the admin's note on a release, if any; otherwise null
 */
public record RevisionContext(RevisionCommand command, String actorUserId, String onBehalfOfUserId, String reason) {

    public RevisionContext {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(actorUserId, "actorUserId");
        boolean actsForUploader = command == RevisionCommand.HELD_RELEASE || command == RevisionCommand.CONFLICT_ACCEPT;
        if (actsForUploader != (onBehalfOfUserId != null)) {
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
            case UPLOAD, LEGACY_UPLOAD -> actorUserId;
            case HELD_RELEASE, CONFLICT_ACCEPT -> onBehalfOfUserId;
            default -> null;
        };
    }

    /** A phone upload on the versioned route, by its uploader. */
    public static RevisionContext upload(String uploaderId) {
        return new RevisionContext(RevisionCommand.UPLOAD, uploaderId, null, null);
    }

    /** An upload on the legacy route, by its uploader. */
    public static RevisionContext legacyUpload(String uploaderId) {
        return new RevisionContext(RevisionCommand.LEGACY_UPLOAD, uploaderId, null, null);
    }

    /** An admin's release of a held upload, for the user who uploaded it, with the admin's note. */
    public static RevisionContext heldRelease(String adminId, String uploaderId, String note) {
        return new RevisionContext(RevisionCommand.HELD_RELEASE, adminId, uploaderId, note);
    }

    /** An admin's delete. */
    public static RevisionContext adminDelete(String adminId) {
        return new RevisionContext(RevisionCommand.ADMIN_DELETE, adminId, null, null);
    }
}
