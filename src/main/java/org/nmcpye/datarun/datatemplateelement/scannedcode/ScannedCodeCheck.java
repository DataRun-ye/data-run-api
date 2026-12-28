package org.nmcpye.datarun.datatemplateelement.scannedcode;

import com.fasterxml.jackson.databind.JsonNode;
import org.nmcpye.datarun.datatemplateelement.FormDataElementConf;
import org.nmcpye.datarun.datatemplateelement.enumeration.ValueType;
import org.nmcpye.datarun.datatemplateelement.scannedcode.CodeProblem.Reason;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The check of scanned-code values against their fields, as an upload runs it: each value must be a normalized code
 * ({@link NormalizedCode#read}) that names one thing ({@link NormalizedCode#level}) of a level the field accepts, and
 * whose product is one of the field's GTINs when the field lists some ({@link ScanSettings}). A field without
 * {@code scan} accepts both levels and any product. An absent value, JSON null or empty text, is not checked: whether a
 * field must hold one is the form's rule.
 *
 * <p>Only what is new is checked: a value is not checked when the stored copy of the same submission already holds it
 * at the same field, in any row. Values are compared per field, never by row: rows are matched by nothing, since a
 * row's {@code _id} may change between two copies of a submission. So a re-send, or an edit of something else, never
 * refuses a code the stored copy holds; a new code, or a code changed, is checked wherever it is. Without a stored
 * copy every value is checked, whatever copy the server keeps apart (see {@code SubmissionUploads}).</p>
 */
public final class ScannedCodeCheck {

    /** A value a field does not accept, and where it is in the submission's form data. */
    public record Refusal(String where, CodeProblem problem) {
    }

    /** One scanned-code field: its name, the keys that lead to its values in form data, and its settings. */
    private record Field(String name, List<String> keys, ScanSettings scan) {
    }

    /**
     * The check of no field: it accepts every value without reading it, so it never opens an engine. Uploads use it
     * while the scanned-code check is off ({@link ScannedCodeCheckSwitch}).
     */
    public static final ScannedCodeCheck NONE = new ScannedCodeCheck(List.of());

    private final List<Field> fields;

    private ScannedCodeCheck(List<Field> fields) {
        this.fields = fields;
    }

    /** The check of a version's scanned-code fields, the processed fields as stored. */
    public static ScannedCodeCheck forFields(Collection<FormDataElementConf> fields) {
        List<Field> scanned = new ArrayList<>();
        if (fields != null) {
            fields.stream()
                .filter(Objects::nonNull)
                .filter(field -> field.getType() == ValueType.ScannedCode && field.getName() != null)
                .forEach(field -> scanned.add(new Field(field.getName(), keysOf(field), field.getScan())));
        }
        return new ScannedCodeCheck(List.copyOf(scanned));
    }

    /**
     * The first new value in {@code formData} that its field does not accept, fields in the version's order and rows
     * in theirs; empty when every value is accepted.
     *
     * @param stored the form data of the stored copy of the same submission, whose values at a field are not checked
     *               again there; null for a new submission, whose values are all checked
     */
    public Optional<Refusal> firstRefusal(JsonNode formData, JsonNode stored) {
        if (formData == null) {
            return Optional.empty();
        }
        for (Field field : fields) {
            Set<JsonNode> held = new HashSet<>();
            valuesAt(field, stored, 0, held);
            Optional<Refusal> refusal = firstRefusal(field, formData, 0, new ArrayDeque<>(), held);
            if (refusal.isPresent()) {
                return refusal;
            }
        }
        return Optional.empty();
    }

    /**
     * The problem of one value for a field with these settings, or empty when the field accepts it or the value is
     * absent.
     *
     * @param scan the field's settings, null for none
     */
    public static Optional<CodeProblem> problemOf(JsonNode value, ScanSettings scan) {
        if (value == null || value.isNull() || value.isMissingNode()) {
            return Optional.empty();
        }
        if (!value.isTextual()) {
            return Optional.of(new CodeProblem(Reason.NOT_TEXT, "it is not text, as a code is: send it as its "
                + "element strings"));
        }
        return problemOf(value.textValue(), scan);
    }

    /**
     * The problem of one text value for a field with these settings, or empty when the field accepts it or the value is
     * empty.
     *
     * @param scan the field's settings, null for none
     */
    public static Optional<CodeProblem> problemOf(String value, ScanSettings scan) {
        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }
        NormalizedCode.Reading reading = NormalizedCode.read(value);
        if (reading.problem() != null) {
            return Optional.of(reading.problem());
        }
        NormalizedCode code = reading.code();
        Optional<CodeLevel> level = code.level();
        if (level.isEmpty()) {
            return Optional.of(new CodeProblem(Reason.NO_INSTANCE, "it names no single thing: a code here needs an "
                + "SSCC (00), or a GTIN (01) with a serial (21)"));
        }
        Set<CodeLevel> accepted = scan == null ? Set.of(CodeLevel.values()) : scan.acceptedLevels();
        if (!accepted.contains(level.get())) {
            return Optional.of(new CodeProblem(Reason.LEVEL_NOT_ACCEPTED, "it names %s, and this field takes %s only"
                .formatted(words(level.get()), accepted.stream().map(ScannedCodeCheck::plural).sorted()
                    .reduce((a, b) -> a + " and " + b).orElse("no code"))));
        }
        Optional<String> product = code.product();
        if (scan != null && scan.getGtins() != null && product.isPresent()
            && !scan.getGtins().contains(product.get())) {
            return Optional.of(new CodeProblem(Reason.PRODUCT_NOT_ACCEPTED,
                "its product, GTIN %s, is not one this field takes".formatted(product.get())));
        }
        return Optional.empty();
    }

    private static String words(CodeLevel level) {
        return switch (level) {
            case LOGISTIC_UNIT -> "a logistic unit, by its SSCC (00)";
            case TRADE_ITEM -> "a trade item, by its GTIN (01) and serial (21)";
        };
    }

    private static String plural(CodeLevel level) {
        return switch (level) {
            case LOGISTIC_UNIT -> "logistic units";
            case TRADE_ITEM -> "trade items";
        };
    }

    /**
     * The keys that lead to the field's values: its path's sections by name, then its own name, as uploads nest form
     * data. A repeated section holds a list of rows.
     */
    private static List<String> keysOf(FormDataElementConf field) {
        String path = field.getPath() == null || field.getPath().isBlank() ? field.getName() : field.getPath();
        List<String> keys = new ArrayList<>(Arrays.asList(path.split("\\.")));
        keys.set(keys.size() - 1, field.getName());
        return List.copyOf(keys);
    }

    /** The values {@code node} holds at the field, in every row, into {@code values}. */
    private static void valuesAt(Field field, JsonNode node, int key, Set<JsonNode> values) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return;
        }
        if (key == field.keys().size()) {
            values.add(node);
        } else if (node.isArray()) {
            node.forEach(row -> valuesAt(field, row, key, values));
        } else if (node.isObject()) {
            valuesAt(field, node.get(field.keys().get(key)), key + 1, values);
        }
    }

    /** @param held the values the stored copy holds at the field, which are not checked again */
    private static Optional<Refusal> firstRefusal(Field field, JsonNode node, int key, Deque<String> rows,
                                                  Set<JsonNode> held) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return Optional.empty();
        }
        if (key == field.keys().size()) {
            return held.contains(node) ? Optional.empty()
                : problemOf(node, field.scan()).map(problem -> new Refusal(where(field, rows), problem));
        }
        if (node.isArray()) {
            String section = key == 0 ? null : field.keys().get(key - 1);
            for (int row = 0; row < node.size(); row++) {
                rows.push(section == null ? "row %d".formatted(row + 1)
                    : "row %d of `%s`".formatted(row + 1, section));
                Optional<Refusal> refusal = firstRefusal(field, node.get(row), key, rows, held);
                rows.pop();
                if (refusal.isPresent()) {
                    return refusal;
                }
            }
            return Optional.empty();
        }
        return node.isObject() ? firstRefusal(field, node.get(field.keys().get(key)), key + 1, rows, held)
            : Optional.empty();
    }

    /** The field by name, and its rows from the innermost: {@code `code` (row 2 of `items`, row 3 of `boxes`)}. */
    private static String where(Field field, Deque<String> rows) {
        String name = "`" + field.name() + "`";
        return rows.isEmpty() ? name : name + " (" + String.join(", ", rows) + ")";
    }
}
