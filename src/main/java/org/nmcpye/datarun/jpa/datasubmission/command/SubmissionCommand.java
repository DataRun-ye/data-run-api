package org.nmcpye.datarun.jpa.datasubmission.command;

import org.nmcpye.datarun.jpa.datasubmission.DataSubmission;
import org.nmcpye.datarun.web.rest.v1.datasubmission.dto.DataSubmissionUploadV1Dto;
import org.nmcpye.datarun.web.rest.v1.intake.HeldDecisionRequest;

import java.util.List;

/**
 * The writes {@link SubmissionCommandService} accepts, each naming the user it acts as. Items keep the shape the
 * route received: the v1 upload DTO is a frozen phone contract. An upload also carries the app version its client
 * reported ({@code X-App-Version}, apps 6.1.0 and later, kept only when well formed), or null: only the log line of a
 * refused item reads it.
 */
public sealed interface SubmissionCommand {

    SubmissionActor actor();

    /** Phone uploads on the versioned route ({@code /bulk?referenceVersion=1}): apps 6.0.2 and later. */
    record Upload(SubmissionActor actor, List<DataSubmissionUploadV1Dto> items, String appVersion)
        implements SubmissionCommand {
    }

    /**
     * Uploads from a practice session ({@code /bulk/practice?referenceVersion=1}, apps 6.1.0 and later): checked like
     * an {@link Upload}, then kept apart as practice instead of saved.
     */
    record PracticeUpload(SubmissionActor actor, List<DataSubmissionUploadV1Dto> items, String appVersion)
        implements SubmissionCommand {
    }

    /**
     * Uploads on the legacy route ({@code /bulk} without {@code referenceVersion=1}): apps before 6.0.2 and API callers.
     * The items are the bodies as the route bound them.
     */
    record LegacyUpload(SubmissionActor actor, List<DataSubmission> items, String appVersion)
        implements SubmissionCommand {
    }

    /** An admin's delete of one submission, named by uid ({@code DELETE /dataSubmission/{uid}}). */
    record Delete(SubmissionActor actor, String uid) implements SubmissionCommand {
    }

    /**
     * An admin's discard of held uploads ({@code POST /admin/heldSubmissions/discard}): either uids, or a filter on one
     * campaign. A discarded upload stays stored and can still be released by uid.
     */
    record DiscardHeld(SubmissionActor actor, HeldDecisionRequest selection) implements SubmissionCommand {
    }

    /**
     * An admin's release of held uploads ({@code POST /admin/heldSubmissions/release}): either uids, or a filter on one
     * campaign. {@code actor} is the admin, whom each decision names; each upload is replayed on behalf of its
     * original submitter, read from the held upload, whom its records name.
     */
    record ReleaseHeld(SubmissionActor actor, HeldDecisionRequest selection) implements SubmissionCommand {
    }
}
