package org.nmcpye.datarun.jpa.intake;

import java.time.Instant;

/**
 * The server-checked context of a held upload, kept beside its payload so
 * admins can find and judge held uploads without opening them.
 *
 * @param submittedBy       the uploader's login
 * @param submittedByUserId the uploader's durable id ({@code app_user.id})
 */
public record HeldContext(
    String activity,
    String orgUnit,
    String orgUnitPath,
    String form,
    String formVersion,
    String team,
    String assignment,
    String submittedBy,
    String submittedByUserId,
    Instant startedAt,
    Instant receivedAt) {
}
