package org.nmcpye.datarun.jpa.datasubmission.repository;

import java.time.Instant;

/**
 * What a submission's own record ({@code data_submission}) holds and its head does not, as the old readers read it:
 * the facts no write changes after creation. Read through the entity's mapping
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
 */
public record SubmissionRecord(
    String id,
    String uid,
    Long serialNumber,
    String form,
    String createdBy,
    Instant createdDate,
    Instant startEntryTime) {
}
