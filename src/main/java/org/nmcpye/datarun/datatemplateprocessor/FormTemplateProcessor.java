package org.nmcpye.datarun.datatemplateprocessor;

import org.nmcpye.datarun.common.IdentifiableObject;
import org.nmcpye.datarun.common.exceptions.IllegalQueryException;
import org.nmcpye.datarun.common.feedback.ErrorCode;
import org.nmcpye.datarun.common.feedback.ErrorMessage;
import org.nmcpye.datarun.datatemplateelement.FormDataElementConf;
import org.nmcpye.datarun.datatemplateprocessor.validation.DefaultTemplateValidator;
import org.nmcpye.datarun.datatemplateprocessor.validation.ScanSettingsValidator;
import org.nmcpye.datarun.datatemplateprocessor.validation.validators.TemplateValidationException;
import org.nmcpye.datarun.jpa.dataelement.DataElement;
import org.nmcpye.datarun.jpa.dataelement.repository.DataElementRepository;
import org.nmcpye.datarun.jpa.option.Option;
import org.nmcpye.datarun.jpa.option.repository.OptionRepository;
import org.nmcpye.datarun.datatemplateelement.DataTemplateVersionInterface;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * @author Hamza Assada 19/03/2025 (7amza.it@gmail.com)
 */
@Component
@Transactional(readOnly = true)
public class FormTemplateProcessor {
    protected final Logger log = LoggerFactory.getLogger(FormTemplateProcessor.class);

    private final DataElementRepository dataElementRepository;

    private final DefaultTemplateValidator validator;

    /** The scan settings' publish check; it reads an entry method's option set by the uid its field names. */
    private final ScanSettingsValidator scanSettings;

    public FormTemplateProcessor(DataElementRepository dataElementRepository,
                                 DefaultTemplateValidator validator,
                                 OptionRepository optionRepository) {

        this.dataElementRepository = dataElementRepository;
        this.validator = validator;
        this.scanSettings = new ScanSettingsValidator(optionSet ->
            optionRepository.findByOptionSetIdIncludingDeleted(optionSet, false).stream()
                .map(Option::getCode).collect(Collectors.toSet()));
    }

    public <T extends DataTemplateVersionInterface> T validate(T formTemplate) {
        log.debug("start validating form template {}", formTemplate.getUid());

        validator.validate(formTemplate);
        return formTemplate;
    }

    public <T extends DataTemplateVersionInterface> DataTemplateVersionInterface processMetadata(T formTemplate) {
        log.debug("start processing form template's metadata {}", formTemplate.getUid());

        final var fieldUids = formTemplate.getFields().stream()
            .map(FormDataElementConf::getId).toList();
        final var dataElements = dataElementRepository.findAllByUidIn(fieldUids);
        validateElementsDataElement(formTemplate, dataElements);

        final var processed = new TemplateElementProcessor(formTemplate).process(dataElements)
            .get();
        requireValidScanSettings(processed);
        return processed;
    }

    /**
     * The scan settings are judged on the processed fields, whose types and names are their data elements', as phones
     * receive them ({@link ScanSettingsValidator}); a refusal answers as the other template validators' do (E1111).
     */
    private void requireValidScanSettings(DataTemplateVersionInterface processed) {
        final var result = scanSettings.validate(processed);
        if (!result.isValid()) {
            throw new TemplateValidationException(result);
        }
    }

    private <T extends DataTemplateVersionInterface> void validateElementsDataElement(T formTemplate, Collection<DataElement> dataTemplateElements) {
        final var fieldUids = formTemplate.getFields().stream()
            .map(FormDataElementConf::getId).toList();
        final var dataElementUids = getUids(dataTemplateElements);
        final var notFoundElementUids = fieldUids.stream()
            .filter(f -> !dataElementUids.contains(f))
            .collect(Collectors.toSet());

        if (!notFoundElementUids.isEmpty()) {
            throw new IllegalQueryException(
                new ErrorMessage(ErrorCode.E1100, formTemplate.getUid(),
                    String.join(", ", String.join("\n", notFoundElementUids))));
        }
    }

    /**
     * Returns a list of uids for the given collection of IdentifiableObjects.
     *
     * @param objects the list of IdentifiableObjects.
     * @return a list of uids.
     */
    public static <T extends IdentifiableObject<?>> Collection<String> getUids(Collection<T> objects) {
        return objects != null ? objects.stream().filter(Objects::nonNull).map(o -> o.getUid())
            .collect(Collectors.toSet()) : null;
    }

}
