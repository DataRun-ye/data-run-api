package org.nmcpye.datarun.submission.normalized;

import java.util.List;
import java.util.Objects;

/**
 * One option of an option set, as a stored value may name it ({@link OptionSetDefinition}).
 *
 * @param id      the option's stored id ({@code option_value.id})
 * @param code    its code, as phones store it; {@code null} when it has none
 * @param labels  its names, as stored: its own name ({@code option_value.name}) first, then its translations whose
 *                {@code property} is {@code name}, in any case and in every locale, never a description; each once
 * @param deleted whether the option is deleted ({@code deleted_at} is set); a stored value may still name it
 */
public record OptionDefinition(String id, String code, List<String> labels, boolean deleted) {

    public OptionDefinition {
        Objects.requireNonNull(id, "id");
        labels = labels == null ? List.of() : List.copyOf(labels);
    }
}
