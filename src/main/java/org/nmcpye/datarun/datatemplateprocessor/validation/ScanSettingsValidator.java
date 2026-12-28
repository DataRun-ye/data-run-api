package org.nmcpye.datarun.datatemplateprocessor.validation;

import org.nmcpye.datarun.datatemplateelement.DataTemplateVersionInterface;
import org.nmcpye.datarun.datatemplateelement.FormDataElementConf;
import org.nmcpye.datarun.datatemplateelement.FormSectionConf;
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
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
 *   <li>an empty {@code accepts}, or a value of it that is no {@link CodeLevel};</li>
 *   <li>an empty {@code levelLabels}, one for a level that is none or that the field does not accept, or one
 *       without a text, with a text without a locale, or with an empty text;</li>
 *   <li>an empty {@code gtins}, or a GTIN that is not 14 digits or whose check digit is wrong;</li>
 *   <li>a {@code fills} target that is no field of the form, is not in the scanned field's repeat scope (a fill
 *       writes beside the scanned field: in the row a scan adds when the field repeats, a plain group inside the row
 *       included, in the record when it does not), or has the wrong type: {@code count} a number field that can
 *       hold a count ({@code IntegerPositive} or {@code IntegerZeroOrPositive}), {@code entryMethod} a Text field,
 *       or a SelectOne field whose option set holds options coded {@code SCANNED} and {@code TYPED}
 *       ({@link ScanFills#ENTRY_METHODS});</li>
 *   <li>an {@code expectedCount} that is empty, is no field of the form, is inside a repeated section, or is not a
 *       number field that can hold a count.</li>
 * </ul>
 */
public final class ScanSettingsValidator implements TemplateValidator {

    private static final String CONTEXT = "scan";
    private static final int GTIN_LENGTH = 14;
    /**
     * The number types a count fits, a counted quantity or an expected count: the whole numbers that are never
     * negative. {@code Number} holds fractions, and {@code Integer} and {@code Number} negatives, which no count is.
     */
    private static final Set<ValueType> COUNT_TYPES = Collections.unmodifiableSet(EnumSet.of(
        ValueType.IntegerPositive, ValueType.IntegerZeroOrPositive));
    private static final String LEVELS =
        Arrays.stream(CodeLevel.values()).map(Enum::name).collect(Collectors.joining(" and "));
    private static final String ENTRY_METHOD_CODES = String.join(" and ", ScanFills.ENTRY_METHODS);

    private final Function<String, Set<String>> optionCodes;

    /**
     * @param optionCodes the codes of an option set's options in use (not deleted), by the option set's uid as a
     *                    field names it; empty for an option set that is none
     */
    public ScanSettingsValidator(Function<String, Set<String>> optionCodes) {
        this.optionCodes = optionCodes;
    }

    @Override
    public <T extends DataTemplateVersionInterface> TemplateValidationResult validate(T template) {
        List<FormDataElementConf> fields = template.getFields() == null ? List.of() : template.getFields();
        Map<String, FormDataElementConf> fieldsByName = fields.stream().filter(Objects::nonNull)
            .filter(f -> f.getName() != null)
            .collect(Collectors.toMap(FormDataElementConf::getName, Function.identity(), (first, second) -> first));
        Map<String, FormSectionConf> sectionsByName = (template.getSections() == null
            ? List.<FormSectionConf>of() : template.getSections()).stream().filter(Objects::nonNull)
            .filter(section -> section.getName() != null)
            .collect(Collectors.toMap(FormSectionConf::getName, Function.identity(), (first, second) -> first));
        RepeatScopes scopes = new RepeatScopes(sectionsByName);

        List<FormValidationError> errors = new ArrayList<>();
        for (FormDataElementConf field : fields) {
            if (field == null || field.getScan() == null) {
                continue;
            }
            List<String> problems = field.getType() == ValueType.ScannedCode
                ? problems(field, fieldsByName, scopes)
                : List.of("scan settings are for a ScannedCode field; this field is " + field.getType());
            problems.forEach(problem ->
                errors.add(new FormValidationError(field.getName(), CONTEXT, new ScanSettingsError(problem))));
        }
        return errors.isEmpty() ? TemplateValidationResult.valid() : TemplateValidationResult.invalid(errors);
    }

    private List<String> problems(FormDataElementConf field, Map<String, FormDataElementConf> fieldsByName,
                                         RepeatScopes scopes) {
        ScanSettings scan = field.getScan();
        List<String> problems = new ArrayList<>();
        scan.unknownSettings().forEach(key ->
            problems.add("scan has no setting `%s`: its settings are %s".formatted(key, ScanSettings.SETTINGS)));
        if (scan.getAccepts() != null) {
            if (scan.getAccepts().isEmpty()) {
                problems.add("accepts is empty: leave it out to accept both levels");
            }
            for (String level : scan.getAccepts()) {
                if (CodeLevel.named(level).isEmpty()) {
                    problems.add("accepts holds `%s`, which is no level: the levels are %s".formatted(level, LEVELS));
                }
            }
        }
        levelLabelProblems(scan).forEach(problems::add);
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
            String scope = scopes.of(field.getParent());
            fillProblem("count", fills.getCount(), COUNT_TYPES::contains, "a number field that can hold a count ("
                + COUNT_TYPES.stream().map(Enum::name).collect(Collectors.joining(", ")) + ")",
                scope, scopes, fieldsByName).ifPresent(problems::add);
            fillProblem("entryMethod", fills.getEntryMethod(),
                type -> type == ValueType.Text || type == ValueType.SelectOne,
                "a Text field, or a SelectOne field whose options are coded " + ENTRY_METHOD_CODES,
                scope, scopes, fieldsByName)
                .or(() -> entryMethodOptionsProblem(fieldsByName.get(fills.getEntryMethod())))
                .ifPresent(problems::add);
        }
        expectedCountProblem(scan.getExpectedCount(), scopes, fieldsByName).ifPresent(problems::add);
        return problems;
    }

    /** The record's expected count: a number field that can hold a count, outside every repeated section. */
    private static Optional<String> expectedCountProblem(String name, RepeatScopes scopes,
                                                         Map<String, FormDataElementConf> fieldsByName) {
        if (name == null) {
            return Optional.empty();
        }
        String needs = "a number field that can hold a count (%s) outside every repeated section"
            .formatted(COUNT_TYPES.stream().map(Enum::name).collect(Collectors.joining(", ")));
        if (name.isBlank()) {
            return Optional.of("expectedCount is empty: name %s, or leave it out".formatted(needs));
        }
        FormDataElementConf target = fieldsByName.get(name);
        if (target == null) {
            return Optional.of("expectedCount names `%s`, which is no field of this form".formatted(name));
        }
        String scope = scopes.of(target.getParent());
        if (scope != null) {
            return Optional.of("expectedCount names `%s`, which is %s: the expected count is the record's, in %s"
                .formatted(name, placeOf(scope), needs));
        }
        if (target.getType() == null || !COUNT_TYPES.contains(target.getType())) {
            return Optional.of("expectedCount names `%s`, whose type is %s: expectedCount needs %s"
                .formatted(name, target.getType(), needs));
        }
        return Optional.empty();
    }

    private static List<String> levelLabelProblems(ScanSettings scan) {
        Map<String, Map<String, String>> labels = scan.getLevelLabels();
        if (labels == null) {
            return List.of();
        }
        if (labels.isEmpty()) {
            return List.of("levelLabels is empty: leave it out to use the app's own words");
        }
        List<String> problems = new ArrayList<>();
        Set<CodeLevel> accepted = scan.acceptedLevels();
        labels.forEach((level, label) -> {
            Optional<CodeLevel> named = CodeLevel.named(level);
            if (named.isEmpty()) {
                problems.add("levelLabels names `%s`, which is no level: the levels are %s".formatted(level, LEVELS));
            } else if (!accepted.contains(named.get())) {
                problems.add(("levelLabels names %s, which accepts leaves out: label only the levels the field "
                    + "accepts").formatted(level));
            }
            if (label == null || label.isEmpty()) {
                problems.add("levelLabels.%s has no text: give one word per locale, or leave the level out"
                    .formatted(level));
                return;
            }
            label.forEach((locale, text) -> {
                if (locale.isBlank()) {
                    problems.add(("levelLabels.%s has a text without a locale: key each text by its locale, such "
                        + "as ar or en").formatted(level));
                } else if (text == null || text.isBlank()) {
                    problems.add("levelLabels.%s has an empty text for `%s`: give the word, or leave the locale out"
                        .formatted(level, locale));
                }
            });
        });
        return problems;
    }

    /**
     * For an {@code entryMethod} that names a SelectOne field: its option set must hold an option for each entry
     * method, as the code the phone writes. Other options may stay.
     */
    private Optional<String> entryMethodOptionsProblem(FormDataElementConf target) {
        if (target == null || target.getType() != ValueType.SelectOne) {
            return Optional.empty();
        }
        String needs = "entryMethod writes %s, so its options need those codes".formatted(
            String.join(" or ", ScanFills.ENTRY_METHODS));
        String optionSet = target.getOptionSet();
        if (optionSet == null || optionSet.isBlank()) {
            return Optional.of("fills.entryMethod names `%s`, a SelectOne field without an option set: %s"
                .formatted(target.getName(), needs));
        }
        Set<String> codes = optionCodes.apply(optionSet);
        List<String> missing = ScanFills.ENTRY_METHODS.stream().filter(code -> !codes.contains(code)).toList();
        if (missing.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of("fills.entryMethod names `%s`, whose option set `%s` has no option coded %s: %s"
            .formatted(target.getName(), optionSet, String.join(" or ", missing), needs));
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
     * @param scope the scanned field's repeat scope ({@link RepeatScopes#of}): null for a field outside any repeated
     *              section
     */
    private static Optional<String> fillProblem(String setting, String name, Predicate<ValueType> type,
                                                String needs, String scope, RepeatScopes scopes,
                                                Map<String, FormDataElementConf> fieldsByName) {
        if (name == null) {
            return Optional.empty();
        }
        String where = "fills." + setting;
        if (name.isBlank()) {
            return Optional.of(
                "%s is empty: name a field of the scanned field's repeat scope, or leave it out".formatted(where));
        }
        FormDataElementConf target = fieldsByName.get(name);
        if (target == null) {
            return Optional.of("%s names `%s`, which is no field of this form".formatted(where, name));
        }
        String targetScope = scopes.of(target.getParent());
        if (!Objects.equals(scope, targetScope)) {
            return Optional.of("%s names `%s`, which is %s: a fill writes beside the scanned field, %s"
                .formatted(where, name, placeOf(targetScope), placeOf(scope)));
        }
        if (target.getType() == null || !type.test(target.getType())) {
            return Optional.of("%s names `%s`, whose type is %s: %s needs %s"
                .formatted(where, name, target.getType(), setting, needs));
        }
        return Optional.empty();
    }

    private static String placeOf(String scope) {
        return scope == null ? "outside any repeated section" : "in the rows of `%s`".formatted(scope);
    }

    /**
     * A field's repeat scope: its nearest repeated section, the field's own section or one it is nested in; none for a
     * field outside every repeated section. A fill writes into the row the scan fills, or into the record, so its
     * target must share the scanned field's scope: the same rows, a plain group inside them included, or none.
     */
    private record RepeatScopes(Map<String, FormSectionConf> sectionsByName) {

        /** The repeat scope of a field in {@code section}, by the repeated section's name; null for none. */
        String of(String section) {
            Set<String> seen = new HashSet<>();
            String at = section;
            while (at != null && seen.add(at)) {
                FormSectionConf conf = sectionsByName.get(at);
                if (conf == null) {
                    return null;
                }
                if (Boolean.TRUE.equals(conf.getRepeatable())) {
                    return at;
                }
                at = conf.getParent();
            }
            return null;
        }
    }
}
