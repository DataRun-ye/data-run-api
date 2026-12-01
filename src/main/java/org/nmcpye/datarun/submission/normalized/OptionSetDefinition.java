package org.nmcpye.datarun.submission.normalized;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * An option set with its options: how a stored value names one of them (feed contract 4). Phones store an option's
 * code; multi-selects often store a translated label instead, which is unambiguous within each set today (16 of 16
 * sets measured, investigation §13, D5c).
 *
 * <p>A text names an option when it is the option's code exactly ({@link #idOfCode}), its name or one of its name
 * translations (never a description) ignoring case and surrounding spaces ({@link #idOfLabel}), or its code ignoring
 * case and surrounding spaces ({@link #idOfCodeIgnoringCase}). A live option wins over a deleted one: live codes are
 * unique within a set, and a deleted option can share its code. A text naming nothing, or several live options, or
 * several deleted ones and no live one, names none: so a code ignoring case names an option only when it is unique in
 * the set that way.</p>
 *
 * <p>Immutable and safe to share between threads.</p>
 */
public final class OptionSetDefinition {

    private final String id;
    private final List<OptionDefinition> options;
    private final Map<String, Set<OptionDefinition>> byCode = new HashMap<>();
    private final Map<String, Set<OptionDefinition>> byLabel = new HashMap<>();
    private final Map<String, Set<OptionDefinition>> byCodeIgnoringCase = new HashMap<>();

    /**
     * @param id      the option set's stored id ({@code option_set.id})
     * @param options its options, deleted ones included
     */
    public OptionSetDefinition(String id, List<OptionDefinition> options) {
        this.id = Objects.requireNonNull(id, "id");
        this.options = List.copyOf(options);
        for (OptionDefinition option : this.options) {
            if (option.code() != null) {
                byCode.computeIfAbsent(option.code(), code -> new LinkedHashSet<>()).add(option);
                if (!option.code().isBlank()) {
                    byCodeIgnoringCase.computeIfAbsent(compared(option.code()), key -> new LinkedHashSet<>())
                        .add(option);
                }
            }
            for (String label : option.labels()) {
                if (label != null && !label.isBlank()) {
                    byLabel.computeIfAbsent(compared(label), key -> new LinkedHashSet<>()).add(option);
                }
            }
        }
    }

    /** The option set's stored id. */
    public String id() {
        return id;
    }

    /** Its options, deleted ones included, in the order given. */
    public List<OptionDefinition> options() {
        return options;
    }

    /** The id of the option whose code this text is exactly, or {@code null} when it names none (class doc). */
    public String idOfCode(String text) {
        return text == null ? null : one(byCode.get(text));
    }

    /**
     * The id of the option one of whose translated labels this text is, ignoring case and surrounding spaces, or
     * {@code null} when it names none (class doc).
     */
    public String idOfLabel(String text) {
        return text == null || text.isBlank() ? null : one(byLabel.get(compared(text)));
    }

    /**
     * The id of the option whose code this text is, ignoring case and surrounding spaces, or {@code null} when it names
     * none, or several (class doc).
     */
    public String idOfCodeIgnoringCase(String text) {
        return text == null || text.isBlank() ? null : one(byCodeIgnoringCase.get(compared(text)));
    }

    private static String one(Set<OptionDefinition> named) {
        if (named == null) {
            return null;
        }
        List<OptionDefinition> live = new ArrayList<>();
        for (OptionDefinition option : named) {
            if (!option.deleted()) {
                live.add(option);
            }
        }
        if (live.size() == 1) {
            return live.get(0).id();
        }
        return live.isEmpty() && named.size() == 1 ? named.iterator().next().id() : null;
    }

    /** A label, or a code ignoring case, as compared: without surrounding spaces, in lower case. */
    private static String compared(String text) {
        return text.strip().toLowerCase(Locale.ROOT);
    }
}
