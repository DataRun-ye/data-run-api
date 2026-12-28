package org.nmcpye.datarun.datatemplateprocessor.validation;

import org.nmcpye.datarun.datatemplateelement.DataTemplateVersionInterface;
import org.nmcpye.datarun.datatemplateelement.FormDataElementConf;
import org.nmcpye.datarun.datatemplateelement.enumeration.ValueType;
import org.nmcpye.datarun.datatemplateelement.scannedcode.CheckDigit;
import org.nmcpye.datarun.datatemplateelement.scannedcode.CodeLevel;
import org.nmcpye.datarun.datatemplateelement.scannedcode.ScanFills;
import org.nmcpye.datarun.datatemplateelement.scannedcode.ScanSettings;
import org.nmcpye.datarun.datatemplateprocessor.validation.validators.FormValidationError;
import org.nmcpye.datarun.datatemplateprocessor.validation.validators.ScanSettingsError;
import org.nmcpye.datarun.datatemplateprocessor.validation.validators.TemplateValidationResult;
import org.nmcpye.datarun.datatemplateprocessor.validation.validators.TemplateValidator;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Checks each field's scan settings ({@link ScanSettings}) on a processed version, where every field carries its data
 * element's type and name, as phones receive them. {@code FormTemplateProcessor.processMetadata} runs it once the
 * fields are processed; it is not one of the validators {@link DefaultTemplateValidator} runs on the version as sent,
 * where a field's type may be missing.
 *
 * <p>Each refusal names the field and the setting:</p>
 * <ul>
 *   <li>settings on a field that is not {@code ScannedCode};</li>
 *   <li>a key the settings, or their {@code fills}, do not have;</li>
 *   <li>an {@code accepts} value that is no {@link CodeLevel};</li>
 *   <li>an empty {@code gtins}, or a GTIN that is not 14 digits or whose check digit is wrong;</li>
 *   <li>a {@code fills} target that is no field of the form, is not in the scanned field's own section (a fill
 *       writes beside the scanned field: in the row a scan adds when the section repeats, in the record when it does
 *       not), or has the wrong type: {@code count} a number field, {@code entryMethod} a Text field.</li>
 * </ul>
 */
public final class ScanSettingsValidator implements TemplateValidator {

    private static final String CONTEXT = "scan";
    private static final int GTIN_LENGTH = 14;

    @Override
    public <T extends DataTemplateVersionInterface> TemplateValidationResult validate(T template) {
        List<FormDataElementConf> fields = template.getFields() == null ? List.of() : template.getFields();
        Map<String, FormDataElementConf> fieldsByName = fields.stream().filter(Objects::nonNull)
            .filter(f -> f.getName() != null)
            .collect(Collectors.toMap(FormDataElementConf::getName, Function.identity(), (first, second) -> first));

        List<FormValidationError> errors = new ArrayList<>();
        for (FormDataElementConf field : fields) {
            if (field == null || field.getScan() == null) {
                continue;
            }
            List<String> problems = field.getType() == ValueType.ScannedCode
                ? problems(field, fieldsByName)
                : List.of("scan settings are for a ScannedCode field; this field is " + field.getType());
            problems.forEach(problem ->
                errors.add(new FormValidationError(field.getName(), CONTEXT, new ScanSettingsError(problem))));
        }
        return errors.isEmpty() ? TemplateValidationResult.valid() : TemplateValidationResult.invalid(errors);
    }

    private static List<String> problems(FormDataElementConf field, Map<String, FormDataElementConf> fieldsByName) {
        ScanSettings scan = field.getScan();
        List<String> problems = new ArrayList<>();
        scan.unknownSettings().forEach(key ->
            problems.add("scan has no setting `%s`: its settings are %s".formatted(key, ScanSettings.SETTINGS)));
        if (scan.getAccepts() != null) {
            for (String level : scan.getAccepts()) {
                if (CodeLevel.named(level).isEmpty()) {
                    problems.add("accepts holds `%s`, which is no level: the levels are %s".formatted(level,
                        Arrays.stream(CodeLevel.values()).map(Enum::name).collect(Collectors.joining(" and "))));
                }
            }
        }
        if (scan.getGtins() != null) {
            if (scan.getGtins().isEmpty()) {
                problems.add("gtins is empty: leave it out to accept any product");
            }
            for (String gtin : scan.getGtins()) {
                gtinProblem(gtin).ifPresent(problems::add);
            }
        }
        ScanFills fills = scan.getFills();
        if (fills != null) {
            fills.unknownSettings().forEach(key -> problems.add(
                "fills has no setting `%s`: its settings are %s".formatted(key, ScanFills.SETTINGS)));
            fillProblem("count", fills.getCount(), ValueType::isNumeric, "a number field (Number or an Integer type)",
                field.getParent(), fieldsByName).ifPresent(problems::add);
            fillProblem("entryMethod", fills.getEntryMethod(), type -> type == ValueType.Text, "a Text field",
                field.getParent(), fieldsByName).ifPresent(problems::add);
        }
        return problems;
    }

    private static Optional<String> gtinProblem(String gtin) {
        if (gtin == null || gtin.length() != GTIN_LENGTH || !CheckDigit.isDigits(gtin)) {
            return Optional.of(
                "gtins holds `%s`, which is not a GTIN: a GTIN here has 14 digits".formatted(gtin));
        }
        if (!CheckDigit.holds(gtin)) {
            return Optional.of("gtins holds `%s`, whose check digit is wrong: it should be %d"
                .formatted(gtin, CheckDigit.of(gtin.substring(0, GTIN_LENGTH - 1))));
        }
        return Optional.empty();
    }

    /**
     * @param section the scanned field's section, its parent: null for a field at the top of the form
     */
    private static Optional<String> fillProblem(String setting, String name, Predicate<ValueType> type,
                                                String needs, String section,
                                                Map<String, FormDataElementConf> fieldsByName) {
        if (name == null) {
            return Optional.empty();
        }
        String where = "fills." + setting;
        if (name.isBlank()) {
            return Optional.of(
                "%s is empty: name a field of the scanned field's section, or leave it out".formatted(where));
        }
        FormDataElementConf target = fieldsByName.get(name);
        if (target == null) {
            return Optional.of("%s names `%s`, which is no field of this form".formatted(where, name));
        }
        if (!Objects.equals(section, target.getParent())) {
            return Optional.of("%s names `%s`, which is %s: a fill writes beside the scanned field, %s"
                .formatted(where, name, placeOf(target.getParent()), placeOf(section)));
        }
        if (target.getType() == null || !type.test(target.getType())) {
            return Optional.of("%s names `%s`, whose type is %s: %s needs %s"
                .formatted(where, name, target.getType(), setting, needs));
        }
        return Optional.empty();
    }

    private static String placeOf(String section) {
        return section == null ? "at the top of the form" : "in section `%s`".formatted(section);
    }
}
