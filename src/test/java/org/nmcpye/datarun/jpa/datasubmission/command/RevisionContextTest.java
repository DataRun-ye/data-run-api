package org.nmcpye.datarun.jpa.datasubmission.command;

import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Attribution;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The uploader a revision names: whose copy the command applies, and so whom a submission it creates is credited to. */
class RevisionContextTest {

    private static final String ADMIN = "01JADMIN000000000000000001";
    private static final String UPLOADER = "01JUPLOADER0000000000000001";

    @Test
    void anUploadsUploaderIsItsActor() {
        assertThat(RevisionContext.upload(UPLOADER).uploaderUserId()).isEqualTo(UPLOADER);
        assertThat(RevisionContext.legacyUpload(UPLOADER).uploaderUserId()).isEqualTo(UPLOADER);
    }

    @Test
    void aReleaseOrAnAcceptNamesTheUploaderItActsForNotTheAdmin() {
        assertThat(RevisionContext.heldRelease(ADMIN, UPLOADER, "note").uploaderUserId()).isEqualTo(UPLOADER);
        assertThat(new RevisionContext(Command.CONFLICT_ACCEPT, new Attribution(ADMIN, UPLOADER, null)).uploaderUserId())
            .isEqualTo(UPLOADER);
    }

    @Test
    void aCommandThatAppliesNoUploadersCopyNamesNoUploader() {
        assertThat(RevisionContext.adminDelete(ADMIN).uploaderUserId()).isNull();
        assertThat(new RevisionContext(Command.EDIT, new Attribution(ADMIN, null, "a reason")).uploaderUserId()).isNull();
    }

    /** Which command names whom is the command handler's rule. */
    @Test
    void theCommandHandlerKeepsTheRuleOfWhoIsNamed() {
        assertThatThrownBy(() -> new RevisionContext(Command.HELD_RELEASE, new Attribution(ADMIN, null, "note")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RevisionContext(Command.UPLOAD, new Attribution(UPLOADER, ADMIN, null)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RevisionContext(Command.MIGRATION, new Attribution(ADMIN, null, null)))
            .as("a system command is never the write path's").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RevisionContext(Command.UPLOAD, new Attribution(null, null, null)))
            .isInstanceOf(NullPointerException.class);
    }
}
