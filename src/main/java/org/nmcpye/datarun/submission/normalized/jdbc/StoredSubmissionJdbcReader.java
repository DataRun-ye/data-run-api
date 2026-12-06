package org.nmcpye.datarun.submission.normalized.jdbc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionHeadReader;
import org.nmcpye.datarun.submission.normalized.StoredSubmission;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reads stored submissions at their head (their newest revision in the journal), by id or in batches, for the feed's
 * publisher, its reconcile and its agreement harness: the one read seam over stored submissions for them. The heads
 * come from the journal's own read of them ({@link SubmissionHeadReader}); this reader adds what a revision leaves out,
 * from the submission's record in {@code data_submission}. The configuration tables they name are read by their own
 * seams: the form by {@link FormDefinitionJdbcReader}, the placement by {@link PlacementJdbcResolver}. Read-only; it
 * opens no transaction of its own, so it reads in the caller's, through the template it is given.
 *
 * <p>A head is the revision's state ({@code form_data} as text, its version, its deleted flag, its pinned form version
 * and placement, the time its state was reached), with what a revision leaves out read from {@code data_submission}:
 * the form, the entry times, the creation time and the creator. No write changes those after creation, so they are
 * read after the heads, in a statement of their own.</p>
 *
 * <p><b>Ids, not uids.</b> A submission names its form ({@code data_submission.template_uid}), its pinned version
 * (the revision's {@code template_version_uid}) and its placement by uid, as phones send them. This reader is the edge
 * where they turn into ids, once: the form and the pinned version through {@link FormDefinitionJdbcReader#ids}, the
 * placement through {@link PlacementJdbcResolver}. Nothing it hands on carries a uid.</p>
 *
 * <p><b>The creator by user id.</b> The creator is read as the submission stores it by id
 * ({@code data_submission.created_by_user_id}, an {@code app_user.id}), written once when the submission is created
 * and filled for older submissions when the column was added. Its login ({@code created_by}) is not read: logins
 * change. A submission that stores no creator id has none: the submissions migrated from MongoDB, and those whose
 * login named no single user when the column was filled.</p>
 */
@Component
public class StoredSubmissionJdbcReader {

    /** What a revision leaves out, the facts no write changes after creation, from the submissions' records. */
    private static final String CREATION_FACTS = """
        SELECT s.id, s.template_uid,
               s.created_date AT TIME ZONE 'UTC' AS created_at,
               s.created_by_user_id,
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
     * The form and pinned version a submission names, as stored: uids, until {@link #resolve} turns them into ids.
     *
     * @param templateUid        {@code data_submission.template_uid}, or {@code null}
     * @param templateVersionUid the head's {@code template_version_uid}, or {@code null} (and always as the record is
     *                           read, before its head names it, and for a head version, which needs the form only)
     */
    private record StoredForm(String templateUid, String templateVersionUid) {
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
        List<SubmissionHeadReader.Head> heads = new SubmissionHeadReader(jdbc).heads(submissionIds);
        if (heads.isEmpty()) {
            return List.of();
        }
        Map<String, CreationFacts> created = new HashMap<>();
        jdbc.query(CREATION_FACTS, new MapSqlParameterSource("ids",
                heads.stream().map(SubmissionHeadReader.Head::submissionId).collect(Collectors.toSet())),
            rs -> {
                created.put(rs.getString("id"), creationFacts(rs));
            });
        // forms and placements resolve once the statements are done: one connection may serve all of them
        Map<String, StoredForm> stored = new HashMap<>();
        for (SubmissionHeadReader.Head head : heads) {
            CreationFacts facts = created.get(head.submissionId());
            if (facts != null) {
                stored.put(head.submissionId(),
                    new StoredForm(facts.form().templateUid(), text(head.metadata(), "template_version_uid")));
            }
        }
        Map<StoredForm, FormDefinitionJdbcReader.FormIds> forms = resolve(stored.values());
        PlacementJdbcResolver placements = new PlacementJdbcResolver(jdbc);
        List<Head> read = new ArrayList<>(heads.size());
        for (SubmissionHeadReader.Head head : heads) {
            CreationFacts facts = created.get(head.submissionId());
            if (facts == null) {
                continue;
            }
            FormDefinitionJdbcReader.FormIds ids = forms.get(stored.get(head.submissionId()));
            read.add(new Head(new StoredSubmission(head.submissionId(), ids.formId(), ids.versionId(), head.document()),
                head.version(), head.deleted(), placements.ofRevision(head.metadata()), facts.createdAt(),
                facts.createdByUserId(), facts.enteredStartAt(), facts.enteredEndAt(), head.changedAt()));
        }
        return read;
    }

    /** What a revision leaves out, as the submission's record stores it, its form still a uid (no pin yet). */
    private record CreationFacts(
        StoredForm form,
        OffsetDateTime createdAt,
        String createdByUserId,
        OffsetDateTime enteredStartAt,
        OffsetDateTime enteredEndAt) {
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
            (rs, n) -> new PageRead(rs.getString("id"), new StoredForm(rs.getString("template_uid"), null)));
        Map<String, Long> versions = new SubmissionHeadReader(jdbc).versions(
            page.stream().map(PageRead::submissionId).toList());
        Map<StoredForm, FormDefinitionJdbcReader.FormIds> forms = resolve(page.stream().map(PageRead::form).toList());
        return page.stream()
            .map(read -> new HeadVersion(read.submissionId(), forms.get(read.form()).formId(),
                versions.get(read.submissionId())))
            .toList();
    }

    /** The ids of the stored forms and pins, each turned into ids once, through the form definitions' seam. */
    private Map<StoredForm, FormDefinitionJdbcReader.FormIds> resolve(Collection<StoredForm> stored) {
        FormDefinitionJdbcReader definitions = new FormDefinitionJdbcReader(jdbc, objectMapper);
        Map<StoredForm, FormDefinitionJdbcReader.FormIds> ids = new HashMap<>();
        for (StoredForm form : stored) {
            ids.computeIfAbsent(form, f -> f.templateUid() == null ? new FormDefinitionJdbcReader.FormIds(null, null)
                : definitions.ids(f.templateUid(), f.templateVersionUid()));
        }
        return ids;
    }

    private static CreationFacts creationFacts(ResultSet rs) throws SQLException {
        return new CreationFacts(
            new StoredForm(rs.getString("template_uid"), null),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getString("created_by_user_id"),
            rs.getObject("entered_start_at", OffsetDateTime.class),
            rs.getObject("entered_end_at", OffsetDateTime.class));
    }

    /** A text the head's metadata stores under the key, or {@code null} when it stores none. */
    private static String text(JsonNode metadata, String key) {
        JsonNode value = metadata.get(key);
        return value == null || value.isNull() ? null : value.asText();
    }
}
