package org.nmcpye.datarun.jpa.datasubmission.command;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.nmcpye.datarun.common.EntitySaveSummaryVM;
import org.nmcpye.datarun.common.exceptions.ErrorCodeException;
import org.nmcpye.datarun.common.exceptions.IllegalQueryException;
import org.nmcpye.datarun.common.feedback.ErrorCode;
import org.nmcpye.datarun.jpa.accessfilter.AssignmentFormAccessService;
import org.nmcpye.datarun.jpa.assignment.Assignment;
import org.nmcpye.datarun.jpa.assignment.repository.AssignmentLock;
import org.nmcpye.datarun.jpa.assignment.repository.AssignmentRepository;
import org.nmcpye.datarun.jpa.datasubmission.DataSubmission;
import org.nmcpye.datarun.jpa.datasubmission.conflict.AccessRefusal;
import org.nmcpye.datarun.jpa.datasubmission.conflict.ComparedState;
import org.nmcpye.datarun.jpa.datasubmission.conflict.ConflictCheck;
import org.nmcpye.datarun.jpa.datasubmission.conflict.ConflictDetection;
import org.nmcpye.datarun.jpa.datasubmission.conflict.PhoneCopy;
import org.nmcpye.datarun.jpa.datasubmission.conflict.StoredState;
import org.nmcpye.datarun.jpa.datasubmission.conflict.UploadRoute;
import org.nmcpye.datarun.jpa.datasubmission.service.DataSubmissionService;
import org.nmcpye.datarun.jpa.datasubmission.service.SubmissionChange;
import org.nmcpye.datarun.jpa.datasubmission.validation.DomainValidationException;
import org.nmcpye.datarun.jpa.datasubmission.validation.StoredSubmissionGuard;
import org.nmcpye.datarun.jpa.datasubmission.validation.StoredSubmissionGuard.Verdict;
import org.nmcpye.datarun.jpa.datasubmissionbatching.job.MigrationRepeatIdGenerator;
import org.nmcpye.datarun.jpa.datatemplate.TemplateVersionContext;
import org.nmcpye.datarun.jpa.datatemplate.dto.DataTemplateInstanceDto;
import org.nmcpye.datarun.jpa.datatemplate.service.TemplateVersionResolver;
import org.nmcpye.datarun.jpa.intake.HoldOutcome;
import org.nmcpye.datarun.jpa.intake.HoldReason;
import org.nmcpye.datarun.jpa.intake.IntakeDecision;
import org.nmcpye.datarun.jpa.intake.IntakeMode;
import org.nmcpye.datarun.jpa.intake.SubmissionIntake;
import org.nmcpye.datarun.jpa.reference.ReferenceSubmissionResolver;
import org.nmcpye.datarun.security.CurrentUserDetails;
import org.nmcpye.datarun.web.rest.v1.datasubmission.dto.DataSubmissionUploadV1Dto;
import org.nmcpye.datarun.web.filter.RequestIdFilter;
import org.nmcpye.datarun.web.rest.v1.datasubmission.mapper.DataSubmissionUploadV1Mapper;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Saves uploaded submissions for {@link SubmissionCommandService}, one at a time, each in its own transaction, and
 * reports failures per submission: one rejected row does not fail the rest of the request (DataRun-ye/data-run-api#37).
 * A submission, the Reference entries it defines and its outbox row commit or roll back together. Phones apply the
 * per-row created/updated/failed result (mobile 5.3.0 and 6.0.x).
 *
 * <p>Each transaction takes the submission lock first ({@link SubmissionLock}): the stored-record guard and the save
 * use the submission it locked, and another change of the submission waits until the transaction ends instead of
 * committing between its reads. Waits are bounded: an item whose submission another change holds past the bound fails
 * as any unexpected failure does. A new submission has nothing to lock; a second save of its uid fails on the uid's
 * unique constraint.</p>
 *
 * <p>Then it shares the row of the assignment the item names ({@link AssignmentLock}), before anything reads the
 * assignment, and keeps the share until it ends. An admin save that changes the assignment waits until the item
 * commits, and only then asks whether the assignment has been used; an item that comes while such a save holds the
 * assignment waits until the save commits, and copies the assignment as the save left it. Items under one assignment
 * do not wait for each other. A held item's checked save lets go of its share when it is rolled back, so its hold
 * shares the assignment again and keeps the item only with the team, org unit and activity it was checked against;
 * when the assignment moved in between, the item is checked again, once.</p>
 *
 * <p>An upload of a stored record by its creator, who lacks the edit permission on it ({@link Verdict#UNCHANGED_ONLY}),
 * may only repeat the record, on either route, live or practice: once its checks pass, and on this route its Reference
 * checks too, a copy whose content the person did not change ({@link SubmissionChange#changesContent}: the values
 * entered, the assignment and the status, not what the server fills in) is answered {@code updated} and, live, writes
 * nothing, not even what the save would refresh; a copy whose content changed is refused for that item alone (E4127),
 * and nothing of it is stored. A held release only ever creates its submission, so it keeps its own rule.</p>
 *
 * <p>Conflict detection ({@link ConflictDetection}, behind its switch) reads each live upload item of a stored
 * submission right after the lock, before the upload checks and before any row id is minted: a copy that changes
 * nothing, or that a server-side change keeps aside, is answered {@code updated} and nothing is written. After a
 * server-side move, so is a changed copy the checks refuse for access. While the uploader has an open conflict, their
 * copy counts there or replaces its copy, and never writes the submission. Practice uploads and held releases are not
 * detected.</p>
 *
 * <p>Only the command service calls this class; it is a separate component so that a held release can replay an
 * upload through it.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SubmissionUploads {

    /**
     * What the phone shows for a submission that failed for an unexpected
     * reason, E4129 with its text; see {@link #failureMessage}. A technical
     * fault is the system administrator's, not the supervisor's.
     */
    public static final String UNEXPECTED_FAILURE = answer(ErrorCode.E4129, ErrorCode.E4129.getMessage());

    private final DataSubmissionService submissionService;
    private final DataSubmissionUploadV1Mapper mapper;
    private final ObjectMapper objectMapper;
    private final AssignmentRepository assignmentRepository;
    private final AssignmentFormAccessService formAccessService;
    private final TemplateVersionResolver templateVersionResolver;
    private final ReferenceSubmissionResolver referenceResolver;
    private final PlatformTransactionManager transactionManager;
    private final SubmissionIntake intake;
    private final StoredSubmissionGuard storedSubmissionGuard;
    private final SubmissionLock submissionLock;
    private final AssignmentLock assignmentLock;
    private final ConflictDetection conflictDetection;

    /**
     * The versioned upload route. Every submission is checked and saved as
     * usual; when {@link SubmissionIntake} holds it (a practice upload, or one
     * started before its campaign's go-live, #42) the save is rolled back and
     * the upload kept aside instead. Either way the phone gets the result of
     * the checked save, so held submissions show as sent. A released upload
     * goes through {@link #saveReleased} instead.
     */
    public EntitySaveSummaryVM save(
        List<DataSubmissionUploadV1Dto> requests,
        SubmissionActor actor,
        IntakeMode mode) {
        if (mode == IntakeMode.RELEASE) {
            throw new IllegalArgumentException("A released upload is saved with its decision: use saveReleased");
        }
        if (requests == null || requests.isEmpty()) {
            return new EntitySaveSummaryVM();
        }

        Instant receivedAt = Instant.now();
        if (mode == IntakeMode.PRACTICE) {
            log.info("Practice upload by user {}: {} submissions checked, kept apart",
                actor.userId(), requests.size());
        }
        RevisionContext revision = RevisionContext.upload(actor.userId());
        return saveEach(
            requests,
            actor,
            DataSubmissionUploadV1Dto::getUid,
            DataSubmissionUploadV1Dto::getForm,
            (request, summary, transaction) -> upsertOne(request, actor, summary, mode, receivedAt, revision),
            objectMapper::valueToTree,
            failure -> { });
    }

    /** What became of a released upload; see {@link #saveReleased}. */
    public enum ReleaseOutcome {
        /** Saved, together with the decision that released it. */
        RELEASED,
        /** The held upload changed after the release read it; nothing was saved. */
        CHANGED,
        /** Its uid was already real data when the replay saved it; nothing was saved. */
        SUPERSEDED,
        /** The checks refused it, or the save failed; see the failure. */
        FAILED
    }

    /**
     * A released upload's outcome.
     *
     * @param failure when the outcome is {@link ReleaseOutcome#FAILED}, the refusal's error code or the failure's
     *                exception type (never its message, which can quote submitted values); else null
     */
    public record Released(ReleaseOutcome outcome, String failure) {
    }

    /**
     * Saves a held upload an admin released, through the same checks and save as a live upload (never held), and
     * records the release in the same transaction: {@code decide} runs after the save and returns false when the
     * held upload changed since the release read it (a re-send refreshed it, or another decision came first). Then
     * the save is rolled back, so the data a release saves is always the copy its decision released.
     *
     * <p>A released copy only ever creates its submission. When the save finds the uid already in the real data (a
     * live upload landed after the release last looked), it is rolled back and the outcome is
     * {@link ReleaseOutcome#SUPERSEDED}: the older held copy never overwrites real data.</p>
     *
     * @param submitter the uploader, whose access the checks read and whom the records name
     * @param release   the release's revision: the admin acting for the uploader, with the admin's note
     */
    public Released saveReleased(
        DataSubmissionUploadV1Dto upload,
        SubmissionActor submitter,
        RevisionContext release,
        BooleanSupplier decide) {
        AtomicReference<ReleaseOutcome> outcome = new AtomicReference<>(ReleaseOutcome.FAILED);
        AtomicReference<RuntimeException> failed = new AtomicReference<>();
        Instant receivedAt = Instant.now();
        saveEach(
            List.of(upload),
            submitter,
            DataSubmissionUploadV1Dto::getUid,
            DataSubmissionUploadV1Dto::getForm,
            (request, itemSummary, transaction) -> {
                IntakeDecision decision = upsertOne(
                    request, submitter, itemSummary, IntakeMode.RELEASE, receivedAt, release);
                if (!itemSummary.getCreated().contains(request.getUid())) {
                    transaction.setRollbackOnly();
                    outcome.set(ReleaseOutcome.SUPERSEDED);
                } else if (decide.getAsBoolean()) {
                    outcome.set(ReleaseOutcome.RELEASED);
                } else {
                    transaction.setRollbackOnly();
                    outcome.set(ReleaseOutcome.CHANGED);
                }
                return decision;
            },
            objectMapper::valueToTree,
            failed::set);
        return failed.get() != null
            ? new Released(ReleaseOutcome.FAILED, SubmissionLog.code(failed.get()))
            : new Released(outcome.get(), null);
    }

    /**
     * The legacy upload route ({@code POST /bulk} without {@code referenceVersion=1}), used by apps before 6.0.2 and
     * by API callers: the same per-submission transactions, with the route's own order of checks.
     * <ol>
     *   <li>The form version, by uid only, before anything else: a missing or unknown version is refused even for a
     *       user who may not submit there.</li>
     *   <li>Missing repeat-row ids.</li>
     *   <li>For a non-admin: the assignment (a missing and an unknown one are both "Assignment is required"), the team
     *       scope (E4114 names the team the upload claims, which phones never send), the form grant (E4122) and the
     *       stored record ({@link StoredSubmissionGuard}).</li>
     *   <li>For everyone: the assignment ("Assignment is required", "Assignment not found"), then the context from the
     *       assignment and the version.</li>
     * </ol>
     * Reference values are not resolved and nothing is held (#42): these apps cannot open Reference forms. The A2
     * goldens pin each difference from the versioned route (W3-*); they end when the route retires (B2).
     */
    public EntitySaveSummaryVM saveLegacy(
        List<DataSubmission> submissions,
        SubmissionActor actor) {
        if (submissions == null || submissions.isEmpty()) {
            return new EntitySaveSummaryVM();
        }

        RevisionContext revision = RevisionContext.legacyUpload(actor.userId());
        return saveEach(
            submissions,
            actor,
            DataSubmission::getUid,
            DataSubmission::getForm,
            (submission, summary, transaction) -> {
                DataSubmission stored = submissionLock.take(submission.getUid());
                assignmentLock.share(submission.getAssignment());
                TemplateVersionContext template = template(() -> templateVersionResolver.resolveByUid(
                    submission.getForm(),
                    submission.getFormVersion()));
                ConflictCheck conflict = detectConflict(UploadRoute.LEGACY, () -> objectMapper.valueToTree(submission),
                    submission, null, stored, template, actor);
                if (conflict.answeredBeforeChecks()) {
                    return answeredUpdated(submission, summary);
                }
                LegacyChecked checked;
                try {
                    checked = checkLegacy(submission, stored, template, actor);
                } catch (ErrorCodeException refusal) {
                    if (!conflict.keepsAsideOnRefusal(accessRefusal(refusal))) {
                        throw refusal;
                    }
                    try {
                        checkScannedCodes(submission, stored, template);
                    } catch (ErrorCodeException codeRefusal) {
                        // Refused for access, as without detection, when the copy could not be kept aside.
                        throw refusal;
                    }
                    conflict.keepAside();
                    return answeredUpdated(submission, summary);
                }
                if (checked.verdict() == Verdict.UNCHANGED_ONLY) {
                    // The legacy route checks no Reference value: a copy whose content the person changed is refused
                    // for its change.
                    if (SubmissionChange.changesContent(stored, submission)) {
                        throw new IllegalQueryException(ErrorCode.E4127);
                    }
                    return answeredUpdated(submission, summary);
                }
                ConflictCheck.Outcome outcome = conflict.afterChecks();
                if (outcome != ConflictCheck.Outcome.APPLY) {
                    // The legacy route checks no Reference value: only a copy kept aside has its codes checked.
                    if (outcome == ConflictCheck.Outcome.KEEP_ASIDE) {
                        checkScannedCodes(submission, stored, template);
                        conflict.keepAside();
                    }
                    return answeredUpdated(submission, summary);
                }
                checkScannedCodes(submission, stored, template);
                submissionService.upsert(submission, stored, summary, revision);
                return IntakeDecision.save();
            },
            submission -> null,
            failure -> { });
    }

    private IntakeDecision upsertOne(
        DataSubmissionUploadV1Dto request,
        SubmissionActor actor,
        EntitySaveSummaryVM summary,
        IntakeMode mode,
        Instant receivedAt,
        RevisionContext revision) {
        DataSubmission submission = mapper.toEntity(request);
        DataSubmission stored = submissionLock.take(submission.getUid());
        assignmentLock.share(submission.getAssignment());
        Assignment assignment = assignmentFor(submission);
        TemplateVersionContext template = templateFor(submission);
        canonicalizeContext(
            submission,
            assignment,
            template.getTemplate());
        ConflictCheck conflict = mode != IntakeMode.LIVE ? ConflictCheck.OFF
            : detectConflict(UploadRoute.VERSIONED, () -> objectMapper.valueToTree(request), submission, assignment,
            stored, template, actor);
        if (conflict.answeredBeforeChecks()) {
            return answeredUpdated(submission, summary);
        }
        Verdict verdict;
        try {
            verdict = authorize(submission, stored, assignment, actor.access(), assignment.getTeam().getUid());
        } catch (ErrorCodeException refusal) {
            if (!conflict.keepsAsideOnRefusal(accessRefusal(refusal))) {
                throw refusal;
            }
            try {
                checkReferences(submission, assignment, template, request);
                checkScannedCodes(submission, stored, template);
            } catch (ErrorCodeException referenceRefusal) {
                // Refused for access today, before its Reference values or codes were read: it stays refused so.
                throw refusal;
            }
            conflict.keepAside();
            return answeredUpdated(submission, summary);
        }
        if (verdict == Verdict.UNCHANGED_ONLY && mode != IntakeMode.RELEASE) {
            boolean changesContent = SubmissionChange.changesContent(stored, submission);
            if (changesContent || mode == IntakeMode.LIVE) {
                // A copy the upload will not save: its Reference refusals stand, as today, and no entry is created,
                // so only a copy that would have been saved is refused for its change.
                checkReferences(submission, assignment, template, request);
                if (changesContent) {
                    throw new IllegalQueryException(ErrorCode.E4127);
                }
                return answeredUpdated(submission, summary);
            }
            // A practice copy whose content is unchanged goes on to be kept as practice, as any practice upload is.
        }
        ConflictCheck.Outcome outcome = conflict.afterChecks();
        if (outcome != ConflictCheck.Outcome.APPLY) {
            checkReferences(submission, assignment, template, request);
            if (outcome == ConflictCheck.Outcome.KEEP_ASIDE) {
                checkScannedCodes(submission, stored, template);
                conflict.keepAside();
            }
            return answeredUpdated(submission, summary);
        }
        IntakeDecision decision = intake.decide(
            mode,
            submission,
            SubmissionIntake.areaChainOf(assignment.getOrgUnit()),
            actor.login(),
            actor.userId(),
            receivedAt);
        generateMissingRepeatIds(submission, template);
        referenceResolver.resolve(
            submission,
            assignment,
            template.getTemplate(),
            request.getReferenceDefinitions());
        checkScannedCodes(submission, stored, template);
        submissionService.upsert(submission, stored, summary, revision);
        return decision;
    }

    /**
     * Conflict detection's check of a live upload item, or {@link ConflictCheck#OFF} for a new submission or with
     * detection off. Detection reads only plain values, built here and only when it runs, from what the upload holds
     * under the submission lock: the copy as received, tagged before any row id is minted; the stored submission's
     * state, its document read exactly as the database prints it ({@link SubmissionLock#documentText}), with whether
     * the uploader made it; and the uploader's user id. Detection keys by ids only: the uids by which the copy and the
     * stored submission name their assignment, as installed phones send them, are turned into ids here.
     *
     * @param copyAssignment the assignment the upload resolved for the copy, or null when it has not yet (the legacy
     *                       route resolves it in its checks)
     */
    private ConflictCheck detectConflict(UploadRoute route, Supplier<JsonNode> uploadItem, DataSubmission submission,
                                         Assignment copyAssignment, DataSubmission stored,
                                         TemplateVersionContext template, SubmissionActor actor) {
        if (stored == null || !conflictDetection.isOn()) {
            return ConflictCheck.OFF;
        }
        String copyAssignmentId = copyAssignment != null
            ? copyAssignment.getId() : assignmentIdOf(submission.getAssignment());
        PhoneCopy copy = new PhoneCopy(route, uploadItem.get(), copyState(submission, copyAssignmentId),
            new MigrationRepeatIdGenerator(template).hasRowsWithoutIds(submission.getFormData()));
        return conflictDetection.check(copy, storedState(stored, submission, copyAssignmentId, actor), actor.userId());
    }

    /** What the conflict comparison reads of a copy: its document, deleted flag, assignment (by id) and status. */
    private static ComparedState copyState(DataSubmission submission, String copyAssignmentId) {
        return new ComparedState(
            submission.getFormData(),
            Boolean.TRUE.equals(submission.getDeleted()),
            copyAssignmentId,
            submission.getStatus() == null ? null : submission.getStatus().name());
    }

    /**
     * The stored submission's state, its document read exactly as the database prints it
     * ({@link SubmissionLock#documentText}), with whether the uploader made it.
     *
     * @param copy             the copy, whose assignment uid names the stored one's id when they are the same
     * @param copyAssignmentId the id of the assignment the copy names
     */
    private StoredState storedState(DataSubmission stored, DataSubmission copy, String copyAssignmentId,
                                    SubmissionActor actor) {
        String storedAssignmentId = Objects.equals(stored.getAssignment(), copy.getAssignment())
            ? copyAssignmentId : assignmentIdOf(stored.getAssignment());
        return new StoredState(
            stored.getId(),
            stored.getLockVersion() == null ? 0 : stored.getLockVersion(),
            submissionLock.documentText(stored.getId()),
            Boolean.TRUE.equals(stored.getDeleted()),
            storedAssignmentId,
            stored.getStatus() == null ? null : stored.getStatus().name(),
            StoredSubmissionGuard.madeBy(stored, actor.access()));
    }

    /** The id of the assignment a phone's uid names, or null when it names none. */
    private String assignmentIdOf(String assignmentUid) {
        return assignmentUid == null ? null
            : assignmentRepository.findByUid(assignmentUid).map(Assignment::getId).orElse(null);
    }

    /**
     * The access refusals of the upload checks that a server-side move can cause, which the move rule keeps aside;
     * null for any other refusal, which stands.
     */
    private static AccessRefusal accessRefusal(ErrorCodeException refusal) {
        ErrorCode code = refusal.getErrorCode();
        if (code == null) {
            return null;
        }
        return switch (code) {
            case E4124 -> AccessRefusal.OUT_OF_SCOPE;
            case E4114 -> AccessRefusal.ASSIGNMENT_REFUSED;
            case E4122 -> AccessRefusal.FORM_NOT_PERMITTED;
            default -> null;
        };
    }

    /**
     * The Reference checks of a copy the upload will not save, against its own assignment, in the save's order (row ids
     * first): a refusal stays a refusal (E4117 to E4121), as today, and no entry is created, so a copy kept aside
     * creates nothing until it is accepted.
     */
    private void checkReferences(DataSubmission submission, Assignment assignment, TemplateVersionContext template,
                                 DataSubmissionUploadV1Dto request) {
        generateMissingRepeatIds(submission, template);
        referenceResolver.check(submission, assignment, template.getTemplate(), request.getReferenceDefinitions());
    }

    /**
     * Refuses a copy that holds a new scanned code its field does not accept (E4130,
     * {@link TemplateVersionContext#scannedCodeRefusal}). Both routes run it on each copy they write, after its
     * Reference values: a copy saved, held, released or kept aside as a conflict. Only what is new to the stored
     * submission is checked: a code is checked unless the stored copy of the same submission already holds it at the
     * same field, so a re-send, or an edit of something else, never refuses a code the stored submission holds,
     * whatever conflict detection does. A copy kept apart (held, practice, or kept aside as a conflict) is never
     * compared with: a new submission is checked in full, and so is a held upload re-sent or released, so a code its
     * field refuses that a held copy holds (as a server before the scanned-code release kept one) is refused when that
     * copy comes again. A copy answered without being written (an unchanged re-send that detection answers, a copy
     * equal to the current state or to the open conflict's) is not checked. While the scanned-code check is switched
     * off, the form version accepts every code ({@link TemplateVersionResolver}), so nothing is refused.
     *
     * @param stored the stored submission, as the submission lock returned it; null for a new one
     */
    private static void checkScannedCodes(DataSubmission submission, DataSubmission stored,
                                          TemplateVersionContext template) {
        template.scannedCodeRefusal(submission.getFormData(), stored == null ? null : stored.getFormData())
            .ifPresent(refusal -> {
                throw new DomainValidationException(ErrorCode.E4130, refusal.where(), refusal.reason());
            });
    }

    /** The upload item is answered {@code updated}, as an unchanged re-send always was, and nothing is written. */
    private static IntakeDecision answeredUpdated(DataSubmission submission, EntitySaveSummaryVM summary) {
        summary.getUpdated().add(submission.getUid());
        return IntakeDecision.save();
    }

    /** What the legacy route's checks found: the assignment the item names, and what it may do to a stored record. */
    private record LegacyChecked(Assignment assignment, Verdict verdict) {
    }

    /**
     * The legacy route's checks and context, in that route's order, after its form version (see {@link #saveLegacy}).
     *
     * @param stored   the stored submission, as the submission lock returned it ({@link SubmissionLock#take})
     * @param template the form version the item names, resolved first
     */
    private LegacyChecked checkLegacy(DataSubmission submission, DataSubmission stored,
                                      TemplateVersionContext template, SubmissionActor actor) {
        generateMissingRepeatIds(submission, template);
        Assignment assignment = submission.getAssignment() == null
            ? null
            : assignmentRepository.findByUid(submission.getAssignment()).orElse(null);
        Verdict verdict = Verdict.APPLY;
        if (!actor.access().isSuper()) {
            if (assignment == null) {
                throw new DomainValidationException("Assignment is required");
            }
            verdict = authorize(submission, stored, assignment, actor.access(), submission.getTeam());
        }
        if (submission.getAssignment() == null) {
            throw new DomainValidationException("Assignment is required");
        }
        if (assignment == null) {
            throw new DomainValidationException("Assignment not found: " + submission.getAssignment());
        }
        canonicalizeContext(submission, assignment, template.getTemplate());
        return new LegacyChecked(assignment, verdict);
    }

    /**
     * Saves one item inside its transaction and says whether to keep it (see {@link SubmissionIntake}); it may also
     * mark the transaction rollback-only.
     */
    @FunctionalInterface
    private interface SaveOne<T> {
        IntakeDecision save(T item, EntitySaveSummaryVM summary, TransactionStatus transaction);
    }

    /**
     * The log line of a refused item names the app version the request's client reported, from the request's log
     * context ({@link RequestIdFilter#MDC_APP_VERSION_KEY}): "none" when it reported none, as apps before 6.1.0, API
     * callers and an administrator's release do.
     */
    private <T> EntitySaveSummaryVM saveEach(
        List<T> items,
        SubmissionActor actor,
        Function<T, String> uidOf,
        Function<T, String> formOf,
        SaveOne<T> save,
        Function<T, JsonNode> payloadOf,
        Consumer<RuntimeException> onFailure) {
        TransactionTemplate perSubmission = new TransactionTemplate(transactionManager);
        perSubmission.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        EntitySaveSummaryVM summary = new EntitySaveSummaryVM();
        for (int index = 0; index < items.size(); index++) {
            T item = items.get(index);
            try {
                EntitySaveSummaryVM itemSummary = saveItem(perSubmission, item, actor, uidOf, formOf, save, payloadOf);
                summary.getCreated().addAll(itemSummary.getCreated());
                summary.getUpdated().addAll(itemSummary.getUpdated());
                summary.getFailed().putAll(itemSummary.getFailed());
            } catch (RuntimeException failure) {
                String uid = Optional.ofNullable(uidOf.apply(item)).orElse("#" + index);
                summary.getFailed().put(uid, failureMessage(failure));
                onFailure.accept(failure);
                // Identifiers and shapes only (SubmissionLog): never the login, a value or an exception's message.
                if (failure instanceof ErrorCodeException refusal) {
                    String appVersion = MDC.get(RequestIdFilter.MDC_APP_VERSION_KEY);
                    log.warn("Submission {} (form {}) from user {} on app {} refused: {}",
                        uid, formOf.apply(item), actor.userId(), appVersion == null ? "none" : appVersion,
                        SubmissionLog.refusal(refusal));
                } else if (SubmissionLog.isUidRace(failure)) {
                    log.warn("Submission {} (form {}) from user {} not saved: another save of the same uid came "
                        + "first: {}", uid, formOf.apply(item), actor.userId(), SubmissionLog.failure(failure));
                } else if (SubmissionLog.isLockTimeout(failure)) {
                    log.warn("Submission {} (form {}) from user {} not saved: another change held it past the "
                        + "submission lock's bound: {}", uid, formOf.apply(item), actor.userId(),
                        SubmissionLog.failure(failure));
                } else {
                    log.error("Submission {} (form {}) from user {} failed unexpectedly: {}",
                        uid, formOf.apply(item), actor.userId(), SubmissionLog.failure(failure));
                }
            }
        }
        return summary;
    }

    /**
     * Saves one item in a transaction of its own, or keeps it held. A hold applies to a held or discarded copy only:
     * when the held copy was released or superseded after this upload was checked, its uid is real data by now. A
     * live upload is then saved again, in a second transaction, as the update of real data it has become (never held);
     * the phone is told the outcome of that save. A practice upload is never saved: it keeps the outcome it was checked
     * with, and its copy is not kept. When its assignment's team, org unit or activity changed between the checked
     * save and the hold, the item is checked again, against the assignment as it is, once: a second move fails it, and
     * the phone sends it again.
     */
    private <T> EntitySaveSummaryVM saveItem(
        TransactionTemplate perSubmission,
        T item,
        SubmissionActor actor,
        Function<T, String> uidOf,
        Function<T, String> formOf,
        SaveOne<T> save,
        Function<T, JsonNode> payloadOf) {
        EntitySaveSummaryVM checked = new EntitySaveSummaryVM();
        IntakeDecision decision = saveInTransaction(perSubmission, item, checked, save);
        HoldOutcome kept = holdIfHeld(item, decision, uidOf, payloadOf);
        if (kept == HoldOutcome.MOVED) {
            checked = new EntitySaveSummaryVM();
            decision = saveInTransaction(perSubmission, item, checked, save);
            kept = holdIfHeld(item, decision, uidOf, payloadOf);
            if (kept == HoldOutcome.MOVED) {
                throw new IllegalStateException("Its assignment moved twice while the upload was checked");
            }
        }
        if (kept != HoldOutcome.FINAL) {
            return checked;
        }
        if (decision.holdReason() == HoldReason.PRACTICE) {
            log.warn("Practice upload {} (form {}) from user {} not kept: its held copy was already decided",
                uidOf.apply(item), formOf.apply(item), actor.userId());
            return checked;
        }
        EntitySaveSummaryVM saved = new EntitySaveSummaryVM();
        IntakeDecision again = saveInTransaction(perSubmission, item, saved, save);
        if (again != null && again.held()) {
            throw new IllegalStateException("Held again after its held copy was decided");
        }
        return saved;
    }

    /** Keeps a held item ({@link SubmissionIntake#hold}); null when its checked save did not hold it. */
    private <T> HoldOutcome holdIfHeld(
        T item, IntakeDecision decision, Function<T, String> uidOf, Function<T, JsonNode> payloadOf) {
        return decision == null || !decision.held()
            ? null : intake.hold(uidOf.apply(item), payloadOf.apply(item), decision);
    }

    private static <T> IntakeDecision saveInTransaction(
        TransactionTemplate perSubmission, T item, EntitySaveSummaryVM itemSummary, SaveOne<T> save) {
        return perSubmission.execute(status -> {
            IntakeDecision outcome = save.save(item, itemSummary, status);
            if (outcome.held()) {
                status.setRollbackOnly();
            }
            return outcome;
        });
    }

    /**
     * The text the phone shows for a submission that was not saved. A refusal
     * the server means (an {@link ErrorCodeException}: no access, an invalid
     * household, a missing assignment) keeps its message. Anything else gets
     * {@link #UNEXPECTED_FAILURE}, because its own message can carry SQL,
     * table names or submitted values. The log line in {@link #saveEach}
     * names the submission, its form and the user's id, and describes the
     * failure by its exception types and where it was thrown, never by its
     * message (see {@link SubmissionLog}). Production 6.4.1 hid such
     * details in the same way when a whole upload failed.
     */
    private static String failureMessage(RuntimeException failure) {
        if (!(failure instanceof ErrorCodeException coded)) {
            return UNEXPECTED_FAILURE;
        }
        String message = Optional.ofNullable(coded.getMessage())
            .filter(text -> !text.isBlank())
            .orElse(coded.getClass().getSimpleName());
        return answer(coded.getErrorCode(), message);
    }

    /** An item's answer: its code first, when it has one, then its text ("E4127: This record ..."). */
    private static String answer(ErrorCode code, String message) {
        return code != null ? code.name() + ": " + message : message;
    }

    private Assignment assignmentFor(DataSubmission submission) {
        if (submission.getAssignment() == null) {
            throw new DomainValidationException("Assignment is required");
        }
        return assignmentRepository.findByUid(submission.getAssignment())
            .orElseThrow(() -> new DomainValidationException(
                "Assignment not found: " + submission.getAssignment()));
    }

    private TemplateVersionContext templateFor(DataSubmission submission) {
        if (submission.getFormVersion() != null) {
            return template(() -> templateVersionResolver.resolveByUid(
                submission.getForm(),
                submission.getFormVersion()));
        }
        if (submission.getVersion() != null) {
            return template(() -> templateVersionResolver.resolveByNumber(
                submission.getForm(),
                submission.getVersion()));
        }
        throw new IllegalQueryException(
            "Submission form version is required");
    }

    /** The resolver's answer, or the phone's refusal of a version the server does not hold (E4128). */
    private static TemplateVersionContext template(Supplier<TemplateVersionContext> resolve) {
        try {
            return resolve.get();
        } catch (TemplateVersionResolver.VersionNotFound missing) {
            throw new IllegalQueryException(ErrorCode.E4128, missing.version(), missing.templateUid());
        }
    }

    private void canonicalizeContext(
        DataSubmission submission,
        Assignment assignment,
        DataTemplateInstanceDto template) {
        submission.setForm(template.getUid());
        submission.setFormVersion(template.getVersionUid());
        submission.setVersion(template.getVersionNumber());
        submission.setAssignment(assignment.getUid());
        submission.setTeam(assignment.getTeam().getUid());
        submission.setTeamCode(assignment.getTeam().getCode());
        submission.setOrgUnit(assignment.getOrgUnit().getUid());
        submission.setOrgUnitCode(assignment.getOrgUnit().getCode());
        submission.setOrgUnitName(assignment.getOrgUnit().getName());
        submission.setActivity(assignment.getActivity().getUid());
    }

    /**
     * The upload checks for a non-admin: the assignment's team is in the user's scope (E4114), the user may submit
     * the form there (E4122), and an existing record may be changed by them ({@link StoredSubmissionGuard}).
     *
     * @param stored        the stored submission, as the submission lock returned it ({@link SubmissionLock#take})
     * @param teamInRefusal the team E4114 names: the assignment's on the versioned route, the claimed one on the
     *                      legacy route
     * @return what the upload may do with a stored record: {@link Verdict#APPLY}, or {@link Verdict#UNCHANGED_ONLY}
     *         for its creator without the edit permission
     */
    private Verdict authorize(
        DataSubmission submission,
        DataSubmission stored,
        Assignment assignment,
        CurrentUserDetails user,
        String teamInRefusal) {
        if (user.isSuper()) {
            return Verdict.APPLY;
        }

        if (!AssignmentFormAccessService.isInTeamScope(user, assignment)) {
            throw new IllegalQueryException(
                ErrorCode.E4114,
                teamInRefusal,
                submission.getUid());
        }
        if (!formAccessService.canSubmitData(
            user,
            assignment,
            submission.getForm())) {
            throw new IllegalQueryException(
                ErrorCode.E4122,
                submission.getForm(),
                assignment.getUid());
        }
        return storedSubmissionGuard.check(submission, stored, user);
    }

    private void generateMissingRepeatIds(
        DataSubmission submission,
        TemplateVersionContext template) {
        ObjectNode root = (ObjectNode) (submission.getFormData() == null
            ? objectMapper.createObjectNode()
            : submission.getFormData().deepCopy());
        int generated = new MigrationRepeatIdGenerator(template)
            .generateMissingIdsForMigration(root, submission.getUid());
        if (generated > 0) {
            submission.setFormData(root);
        }
    }
}
