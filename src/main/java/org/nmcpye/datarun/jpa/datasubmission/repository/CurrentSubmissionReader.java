package org.nmcpye.datarun.jpa.datasubmission.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.nmcpye.datarun.common.enumeration.FlowStatus;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Attribution;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.State;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Subject;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Submission;
import org.nmcpye.datarun.jpa.user.repository.UserRepository;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Types;
import java.time.Instant;
import java.util.Optional;

/**
 * The old analytics' adapter (the old ETL's one way into submissions): a submission's current state in the terms the
 * old analytics key and copy, uids and logins. It reads the submission through the journal's API by the uid the outbox
 * names it by, the one lookup by the phones' uid this adapter may make (G3 in {@code NewCodeSeamsTest}), and turns
 * what the API gives by id back into the uids of the rows it names. The old analytics never shape the core: the core
 * gains nothing for them, and this adapter is old code, read-only, in the caller's transaction.
 *
 * <ul>
 *   <li><b>From the journal's API:</b> the head's state (form version, placement, progress status, deleted, version,
 *       values) and the identity record's form and creation time.</li>
 *   <li><b>The team</b> is the assignment's team, by decision A3: a used assignment keeps its team (E1124), and the
 *       state stores none.</li>
 *   <li><b>From the old row</b> ({@link LegacyRowFields}), legacy reading legacy until R3: the serial number, which
 *       only the old analytics key by, so the core does not carry it (N63); and the two fields the journal does not
 *       carry for older submissions, the creator's login and the start of filling the form.</li>
 *   <li><b>The last modifier's login</b> is that of the user the head's change is credited to, read by id from the
 *       accounts when it is read.</li>
 * </ul>
 *
 * <p>An id that names no row gives no uid, as a stored uid that named nothing gave the API no id.</p>
 *
 * <p>A stored submission whose journal holds no accepted revision is an integrity error (integrity check 11a): every
 * stored submission has a baseline or a revision, written in the transaction of its change. The read fails, so the
 * old ETL retries the outbox row and ends it dead with the failure recorded, never dead at once as a submission
 * removed outside the application.</p>
 */
@Component
@RequiredArgsConstructor
public class CurrentSubmissionReader {

    /** The uids of the rows a submission's ids name, and the assignment's team: one statement. */
    private static final String UIDS = """
        SELECT (SELECT t.uid FROM data_template t WHERE t.id = :formId) AS form,
               (SELECT v.uid FROM data_template_version v WHERE v.id = :formVersionId) AS form_version,
               (SELECT a.uid FROM assignment a WHERE a.id = :assignmentId) AS assignment,
               (SELECT tm.uid FROM assignment a JOIN team tm ON tm.id = a.team_id WHERE a.id = :assignmentId) AS team,
               (SELECT c.uid FROM activity c WHERE c.id = :activityId) AS activity,
               (SELECT o.uid FROM org_unit o WHERE o.id = :orgUnitId) AS org_unit""";

    /**
     * A submission's current state with the facts fixed at its creation, named as {@code DataSubmission} names them.
     *
     * @param formVersion    the pinned form version's uid
     * @param assignment     the assignment's uid
     * @param activity       the activity's uid
     * @param team           the uid of the assignment's team
     * @param orgUnit        the org unit's uid, the subject's
     * @param status         the progress status, or {@code null}
     * @param deleted        whether the submission is deleted at its head
     * @param version        the head's version
     * @param formData       the head's document, parsed as Hibernate parses the entity's {@code form_data};
     *                       {@code null} when the head holds none
     * @param lastModifiedBy the login of the user the head's change is credited to: the uploader an admin acted for (a
     *                       held upload's release), else the actor. {@code null} for a baseline, which names no user;
     *                       never the creator in its place, who may not be the user who last changed it
     */
    public record CurrentSubmission(
        String id,
        String uid,
        Long serialNumber,
        String form,
        String formVersion,
        String assignment,
        String activity,
        String team,
        String orgUnit,
        FlowStatus status,
        boolean deleted,
        long version,
        JsonNode formData,
        String createdBy,
        Instant createdDate,
        Instant startEntryTime,
        String lastModifiedBy) {
    }

    private final SubmissionJournal journal;
    private final DataSubmissionRepository submissions;
    private final UserRepository users;
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    /**
     * The current state of the submission an installed phone names by this uid, or empty when no submission is stored
     * by it.
     *
     * @throws IllegalStateException when a submission is stored by it but its journal holds no accepted revision
     */
    public Optional<CurrentSubmission> byUid(String uid) {
        Optional<Submission> accepted = journal.submissionByClientUid(uid);
        if (accepted.isEmpty() && Boolean.TRUE.equals(submissions.existsByUid(uid))) {
            throw new IllegalStateException("Submission " + uid + " is stored, but its journal holds no accepted "
                + "revision: an integrity error, not a submission removed outside the application");
        }
        return accepted.map(submission -> {
            LegacyRowFields legacy = submissions.findLegacyRowFields(submission.id())
                .orElseThrow(() -> new IllegalStateException("Submission " + submission.id() + " has no row"));
            State state = submission.head().state();
            Uids uids = uids(submission);
            return new CurrentSubmission(submission.id(), uid, legacy.serialNumber(), uids.form(),
                uids.formVersion(), uids.assignment(), uids.activity(), uids.team(), uids.orgUnit(),
                state.progressStatus() == null ? null : FlowStatus.valueOf(state.progressStatus().name()),
                state.deleted(), submission.head().version(), document(submission), legacy.createdBy(),
                submission.identity().created() == null ? null : submission.identity().created().toInstant(),
                legacy.startEntryTime(), login(submission.head().attribution()));
        });
    }

    private record Uids(String form, String formVersion, String assignment, String team, String activity,
                        String orgUnit) {
    }

    private Uids uids(Submission submission) {
        State state = submission.head().state();
        Subject subject = state.subject();
        return jdbc.queryForObject(UIDS, new MapSqlParameterSource()
                .addValue("formId", submission.identity().formId(), Types.VARCHAR)
                .addValue("formVersionId", state.formVersionId(), Types.VARCHAR)
                .addValue("assignmentId", state.assignmentId(), Types.VARCHAR)
                .addValue("activityId", state.activityId(), Types.VARCHAR)
                .addValue("orgUnitId", subject != null && subject.type() == Subject.Type.ORG_UNIT ? subject.id() : null,
                    Types.VARCHAR),
            (rs, n) -> new Uids(rs.getString("form"), rs.getString("form_version"), rs.getString("assignment"),
                rs.getString("team"), rs.getString("activity"), rs.getString("org_unit")));
    }

    /**
     * The login of the user the head's change is credited to, by id: the one the actor acted for, else the actor. A
     * held release records the admin as actor and the uploader as on-behalf-of, and is the uploader's submission. Both
     * ids reference {@code app_user}, so a user is always found; a baseline names no user and gets none.
     */
    private String login(Attribution attribution) {
        String userId = attribution.onBehalfOfUserId() != null ? attribution.onBehalfOfUserId()
            : attribution.actorUserId();
        return userId == null ? null : users.findLoginById(userId).orElse(null);
    }

    /**
     * The document as the entity holds it: Hibernate reads a {@code jsonb} column's text with Jackson's
     * {@code readValue(text, JsonNode)} on a mapper whose tree reading this one shares (decimals as doubles).
     */
    private JsonNode document(Submission submission) {
        SubmissionJournal.Document document = submission.head().state().document();
        if (document == null) {
            return null;
        }
        try {
            return objectMapper.readValue(document.text(), JsonNode.class);
        } catch (JsonProcessingException e) {
            // the column is jsonb, which always prints as JSON; the message is the kind of failure, never the text
            throw new IllegalStateException("Submission " + submission.id() + " has a document that is not JSON: "
                + e.getClass().getSimpleName());
        }
    }
}
