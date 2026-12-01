package org.nmcpye.datarun.jpa.datasubmission.revision;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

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
        assertThat(new RevisionContext(RevisionCommand.CONFLICT_ACCEPT, ADMIN, UPLOADER, null).uploaderUserId())
            .isEqualTo(UPLOADER);
    }

    @Test
    void aCommandThatAppliesNoUploadersCopyNamesNoUploader() {
        assertThat(RevisionContext.adminDelete(ADMIN).uploaderUserId()).isNull();
        assertThat(new RevisionContext(RevisionCommand.EDIT, ADMIN, null, "a reason").uploaderUserId()).isNull();
    }
}
