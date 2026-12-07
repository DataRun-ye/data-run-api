package org.nmcpye.datarun.jpa.datasubmission.repository;

import java.time.Instant;

/**
 * The two fields the old analytics read from the old row because the journal does not carry them for older
 * submissions: legacy reading legacy, until R2 moves the capture times into converted items and R3 retires the old
 * analytics or lets them do without (docs/features/submissions/README.md, the journal's shape). Read through the
 * entity's mapping ({@link DataSubmissionRepository#findLegacyRowFields}), so each value is typed exactly as the entity
 * reads it, without loading the entity.
 *
 * @param createdBy      the creator's login, as stored when the submission was created
 * @param startEntryTime the creating upload's start of filling the form, or {@code null}
 */
public record LegacyRowFields(String createdBy, Instant startEntryTime) {
}
