package org.nmcpye.datarun.jpa.datasubmission.repository;

import java.time.Instant;

/**
 * What the old analytics read from the old row, legacy reading legacy (docs/features/submissions/README.md, the
 * journal's shape). Read through the entity's mapping ({@link DataSubmissionRepository#findLegacyRowFields}), so each
 * value is typed exactly as the entity reads it, without loading the entity.
 * <ul>
 *   <li>The serial number: only the old analytics key by it, and they never shape the core (N63), so the journal's
 *       API does not carry it. It stays on the row until the old analytics retire (R3).</li>
 *   <li>The creator's login and the start of filling the form: the journal does not carry them for older submissions,
 *       until R2 moves the capture times into converted items and R3 retires the old analytics or lets them do
 *       without.</li>
 * </ul>
 *
 * @param serialNumber   the serial number the database assigned the submission
 * @param createdBy      the creator's login, as stored when the submission was created
 * @param startEntryTime the creating upload's start of filling the form, or {@code null}
 */
public record LegacyRowFields(Long serialNumber, String createdBy, Instant startEntryTime) {
}
