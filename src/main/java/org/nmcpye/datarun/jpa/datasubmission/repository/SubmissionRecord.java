package org.nmcpye.datarun.jpa.datasubmission.repository;

import java.time.Instant;

/**
 * What a submission's own record ({@code data_submission}) holds and its head does not, as the old readers read it:
 * the facts no write changes after creation, and the last modifier's login. Read through the entity's mapping
 * ({@link DataSubmissionRepository#findRecordByUid}), so each value is typed exactly as the entity reads it, without
 * loading the entity.
 *
 * @param id             the submission's id
 * @param uid            the uid the phone named it by
 * @param serialNumber   its serial number
 * @param form           its form's uid ({@code template_uid}); a submission never changes form
 * @param createdBy      its creator's login, as stored when it was created
 * @param createdDate    when it was stored
 * @param startEntryTime the phone's start of filling the form, or {@code null}
 * @param lastModifiedBy the login of the user whose change the row last saved. The journal records actors by id and no
 *                       login ({@code journal.submission_revision_metadata()} leaves the login audit columns out), and a
 *                       baseline names no actor at all, so it is read from the row: the one state column the old
 *                       readers still read there
 */
public record SubmissionRecord(
    String id,
    String uid,
    Long serialNumber,
    String form,
    String createdBy,
    Instant createdDate,
    Instant startEntryTime,
    String lastModifiedBy) {
}
