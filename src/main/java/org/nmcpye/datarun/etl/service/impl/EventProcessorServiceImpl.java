package org.nmcpye.datarun.etl.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.nmcpye.datarun.etl.dto.FlattenSubmission;
import org.nmcpye.datarun.etl.model.SubmissionContext;
import org.nmcpye.datarun.etl.model.TemplateContext;
import org.nmcpye.datarun.etl.repository.EventEntityJdbcRepository;
import org.nmcpye.datarun.etl.repository.TallCanonicalJdbcRepository;
import org.nmcpye.datarun.etl.service.EventProcessorService;
import org.nmcpye.datarun.etl.service.SubmissionNotFoundException;
import org.nmcpye.datarun.jpa.datasubmission.repository.CurrentSubmissionReader;
import org.nmcpye.datarun.jpa.datasubmission.repository.CurrentSubmissionReader.CurrentSubmission;
import org.nmcpye.datarun.jpa.datatemplate.CanonicalElement;
import org.nmcpye.datarun.jpa.datatemplate.repository.CanonicalElementRepository;
import org.nmcpye.datarun.outbox.dto.OutboxDto;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class EventProcessorServiceImpl implements EventProcessorService {

    private final CurrentSubmissionReader submissions;
    private final TransformServiceV2 transformService;
    private final TallCanonicalJdbcRepository tallRepo;
    private final CanonicalElementRepository canonicalElementRepository;
    private final EventEntityJdbcRepository eventJdbcRepository;

    /**
     * Projects one claimed outbox row into tall and events, inside the caller's transaction. Any failure propagates;
     * the caller records the row's outcome. It projects the submission's current state, read from its head in the
     * journal, with what its record holds beside it ({@link CurrentSubmissionReader}).
     *
     * @param outbox the claimed outbox DTO (event type, submission uid, and the ingest id its claim assigned)
     */
    @Override
    public void processEvent(OutboxDto outbox) {
        if (outbox == null) return;
        final var ingestId = outbox.getIngestId();

        final Long outboxId = outbox.getOutboxId();
        final String eventType = outbox.getEventType() == null ? "SAVE" : outbox.getEventType().toUpperCase();
        if ("DELETE".equals(eventType)) {
            eventJdbcRepository.markAllAsDeletedForSubmission(outbox.getSubmissionUid());
            log.debug("Deleted events rows for submission_uid={} (outboxId={})",
                outbox.getSubmissionUid(), outboxId);
            return;
        }

        final CurrentSubmission submission = submissions.byUid(outbox.getSubmissionUid())
            .orElseThrow(SubmissionNotFoundException::new);
        JsonNode payload = submission.formData();

        final SubmissionContext submissionContext = context(submission)
            .ingestId(ingestId)
            .outboxId(outboxId);

        // 3) load CE metadata for templateVersionUid and index by canonical_element_id
        var elements = canonicalElementRepository
            .findByTemplateUid(submission.form());
        var allCEsMap = elements.stream()
            .collect(Collectors.toMap(CanonicalElement::getId, Function.identity()));
        var repeatEsMap = elements.stream()
            .filter(CanonicalElement::isRepeatCE)
            .collect(Collectors.toMap(CanonicalElement::getId, Function.identity()));

        TemplateContext templateContext = TemplateContext.builder()
            .allCanonicalElementsMap(allCEsMap)
            .repeatCanonicalElementsMap(repeatEsMap)
            .build();

        // SAVE / UPDATE / REPLACE / BACKFILL -> mapping + upsert
        // JSON Traverse transform
        FlattenSubmission flattenSubmission = transformService.transform(payload,
            false, submissionContext.submissionUid(), templateContext);


        if (flattenSubmission == null) {
            // nothing to persist -> still a successful processing
            return;
        }

        // idempotent upsert: unique constraint on instance_key + canonical_element_uid prevents duplicates
        log.debug("About to upsert {} events and {} tall rows for submissionUid={}",
            flattenSubmission.eventRows().size(), flattenSubmission.tallCanonicalRows().size(), submission.uid());
        tallRepo.upsertBatch(submissionContext, flattenSubmission.tallCanonicalRows());
        eventJdbcRepository.patchUpsertEvents(submissionContext, flattenSubmission.eventRows());
    }

    /**
     * What the outputs key and stamp a submission's rows with. A deleted submission's rows are stamped deleted now: a
     * change's event is DELETE whenever it leaves the submission deleted, so this reads a deletion that came after the
     * change being projected.
     */
    private static SubmissionContext context(CurrentSubmission submission) {
        return SubmissionContext.builder()
            .startTime(submission.startEntryTime())
            .submissionCreationTime(submission.createdDate())
            .assignmentUid(submission.assignment())
            .activityUid(submission.activity())
            .orgUnitUid(submission.orgUnit())
            .teamUid(submission.team())
            .templateVersionUid(submission.formVersion())
            .templateUid(submission.form())
            .submissionSerial(submission.serialNumber())
            .submissionUid(submission.uid())
            .createdBy(submission.createdBy())
            .lastModifiedBy(submission.lastModifiedBy())
            .submissionId(submission.id())
            .version((int) submission.version())
            .status(submission.status())
            .deletedAt(submission.deleted() ? Instant.now() : null)
            .build();
    }
}
