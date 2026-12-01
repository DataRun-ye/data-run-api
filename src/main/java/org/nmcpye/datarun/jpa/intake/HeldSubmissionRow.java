package org.nmcpye.datarun.jpa.intake;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;

/**
 * One held upload (table {@code held_submission}). The admin routes answer it as it is: the user ids stay out of
 * that payload, which names both users by login as before.
 *
 * @param uid               the submission's uid
 * @param submittedByUserId the uploader's durable id ({@code app_user.id}); null for an older upload whose login
 *                          resolved to no single user
 * @param decidedByUserId   the durable id of the admin who made the last decision, if any
 * @param payload           the upload exactly as received; null (and left out of JSON) when not loaded
 */
public record HeldSubmissionRow(
    String uid,
    HoldReason reason,
    HeldState state,
    String activity,
    String orgUnit,
    String orgUnitPath,
    String form,
    String formVersion,
    String team,
    String assignment,
    String submittedBy,
    @JsonIgnore String submittedByUserId,
    Instant startedAt,
    Instant receivedAt,
    String goLiveRule,
    Instant liveFrom,
    String decidedBy,
    @JsonIgnore String decidedByUserId,
    Instant decidedAt,
    String note,
    String lastReleaseError,
    Instant lastModifiedDate,
    @JsonInclude(JsonInclude.Include.NON_NULL) JsonNode payload) {
}
