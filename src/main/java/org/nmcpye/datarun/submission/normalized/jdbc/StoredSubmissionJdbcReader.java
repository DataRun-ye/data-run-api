package org.nmcpye.datarun.submission.normalized.jdbc;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.State;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.Submission;
import org.nmcpye.datarun.submission.normalized.StoredSubmission;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reads stored submissions at their head (their newest accepted revision), by id or in batches, for the feed's
 * publisher, its reconcile and its agreement harness: the one read seam over stored submissions for them. The heads and
 * the facts fixed at creation come from the journal's API ({@link SubmissionJournal}), by id; this reader adds the
 * assignment's team, by decision A3, through {@link PlacementJdbcResolver}, and the entry times, from the submission's
 * row. Read-only; it opens no transaction of its own, so it reads in the caller's, through the template it is given.
 *
 * <p><b>Entry times</b> are the row's ({@code start_entry_time}, {@code finished_entry_time}): the creating upload's,
 * as the feed's contract publishes them. The journal's {@code entered} has the meaning of the upload that made each
 * item, which for most older items is unknown; which the feed publishes is its fate's question, with R1's change to
 * those times (docs/features/submissions/README.md, the journal's shape).</p>
 *
 * <p><b>Paging</b> stays a read of {@code data_submission} in id order, with each submission's form by its stored uid
 * through {@link FormDefinitionJdbcReader#ids}; the versions come from the journal. The journal's API offers no page,
 * by decision, while the feed is parked.</p>
 */
@Component
public class StoredSubmissionJdbcReader {

    /** The entry times the feed publishes, the creating upload's, from the submissions' rows. */
    private static final String ENTERED = """
        SELECT s.id,
               s.start_entry_time AT TIME ZONE 'UTC' AS entered_start_at,
               s.finished_entry_time AT TIME ZONE 'UTC' AS entered_end_at
        FROM data_submission s
        WHERE s.id IN (:ids)""";

    /** The stored submissions after a submission id, in id order, each with its form. */
    private static final String PAGE = """
        SELECT s.id, s.template_uid
        FROM data_submission s
        WHERE s.id > :after
        ORDER BY s.id
        LIMIT :limit""";

    /**
     * A stored submission at its head.
     *
     * @param submission      what the submission normalizer reads: id, form id, pinned version id, document text
     * @param version         the head's version
     * @param deleted         whether the head is deleted
     * @param placement       what the head is tied to, as ids
     * @param createdAt       when the submission was stored
     * @param createdByUserId the id of the user who first sent it (its creator), or {@code null} when it stores
     *                        none
     * @param enteredStartAt  the phone's start of filling the form, or {@code null}
     * @param enteredEndAt    the phone's end of filling the form, or {@code null}
     * @param changedAt       when the head's state was reached: its change's time, or for a baseline the time it
     *                        recorded
     */
    public record Head(
        StoredSubmission submission,
        long version,
        boolean deleted,
        Placement placement,
        OffsetDateTime createdAt,
        String createdByUserId,
        OffsetDateTime enteredStartAt,
        OffsetDateTime enteredEndAt,
        OffsetDateTime changedAt) {
    }

    /**
     * A stored submission's id and form, and its head's version.
     *
     * @param submissionId the submission's id
     * @param formId       its form's id, or {@code null} when the form it names is not stored
     * @param version      its head's version, or {@code null} when the journal holds no revision of it
     */
    public record HeadVersion(String submissionId, String formId, Long version) {
    }

    /**
     * The form a submission's row names, as stored: a uid, until {@link #resolve} turns it into an id.
     *
     * @param templateUid {@code data_submission.template_uid}, or {@code null}
     */
    private record StoredForm(String templateUid) {
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public StoredSubmissionJdbcReader(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /** The submission at its head, or empty when it is not stored or the journal holds no revision of it. */
    public Optional<Head> head(String submissionId) {
        List<Head> heads = heads(Set.of(submissionId));
        return heads.isEmpty() ? Optional.empty() : Optional.of(heads.get(0));
    }

    /** These submissions at their heads, in no particular order; one not stored, or without a revision, is left out. */
    public List<Head> heads(Collection<String> submissionIds) {
        if (submissionIds.isEmpty()) {
            return List.of();
        }
        List<Submission> submissions = new SubmissionJournal(jdbc).submissions(submissionIds);
        if (submissions.isEmpty()) {
            return List.of();
        }
        Map<String, Entered> entered = new HashMap<>();
        jdbc.query(ENTERED, new MapSqlParameterSource("ids",
                submissions.stream().map(Submission::id).collect(Collectors.toSet())),
            rs -> {
                entered.put(rs.getString("id"), new Entered(rs.getObject("entered_start_at", OffsetDateTime.class),
                    rs.getObject("entered_end_at", OffsetDateTime.class)));
            });
        Map<String, String> teams = new PlacementJdbcResolver(jdbc).teamsOfAssignments(submissions.stream()
            .map(submission -> submission.head().state().assignmentId()).filter(Objects::nonNull).toList());
        List<Head> read = new ArrayList<>(submissions.size());
        for (Submission submission : submissions) {
            State state = submission.head().state();
            Entered times = entered.getOrDefault(submission.id(), new Entered(null, null));
            read.add(new Head(new StoredSubmission(submission.id(), submission.identity().formId(),
                state.formVersionId(), state.document() == null ? null : state.document().text()),
                submission.head().version(), state.deleted(), placement(state, teams),
                submission.identity().created(), submission.identity().creatorId(), times.start(), times.end(),
                submission.head().changedAt()));
        }
        return read;
    }

    /** The row's entry times. */
    private record Entered(OffsetDateTime start, OffsetDateTime end) {
    }

    /** What the head is tied to, as ids: its activity, its subject, its assignment and that assignment's team (A3). */
    private static Placement placement(State state, Map<String, String> teams) {
        return new Placement(state.activityId(), state.subject() == null ? null : state.subject().type().name(),
            state.subject() == null ? null : state.subject().id(), state.assignmentId(),
            state.assignmentId() == null ? null : teams.get(state.assignmentId()));
    }

    /** A stored submission's id and form, its form still stored as a uid. */
    private record PageRead(String submissionId, StoredForm form) {
    }

    /**
     * The stored submissions after {@code after} in id order, at most {@code limit}, with their forms and their heads'
     * versions: a pass over every submission in pages, as reconcile and the agreement harness make it.
     */
    public List<HeadVersion> headVersionsAfter(String after, int limit) {
        List<PageRead> page = jdbc.query(PAGE,
            new MapSqlParameterSource().addValue("after", after).addValue("limit", limit),
            (rs, n) -> new PageRead(rs.getString("id"), new StoredForm(rs.getString("template_uid"))));
        Map<String, Long> versions = new SubmissionJournal(jdbc).versions(
            page.stream().map(PageRead::submissionId).toList());
        Map<StoredForm, FormDefinitionJdbcReader.FormIds> forms = resolve(page.stream().map(PageRead::form).toList());
        return page.stream()
            .map(read -> new HeadVersion(read.submissionId(), forms.get(read.form()).formId(),
                versions.get(read.submissionId())))
            .toList();
    }

    /** The ids of the stored forms, each turned into an id once, through the form definitions' seam. */
    private Map<StoredForm, FormDefinitionJdbcReader.FormIds> resolve(Collection<StoredForm> stored) {
        FormDefinitionJdbcReader definitions = new FormDefinitionJdbcReader(jdbc, objectMapper);
        Map<StoredForm, FormDefinitionJdbcReader.FormIds> ids = new HashMap<>();
        for (StoredForm form : stored) {
            ids.computeIfAbsent(form, f -> f.templateUid() == null ? new FormDefinitionJdbcReader.FormIds(null, null)
                : definitions.ids(f.templateUid(), null));
        }
        return ids;
    }
}
