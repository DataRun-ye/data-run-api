package org.nmcpye.datarun.submission.normalized;

import com.fasterxml.jackson.databind.JsonNode;
import org.nmcpye.datarun.datatemplateelement.enumeration.ValueType;

import java.util.Objects;

/**
 * A stored value that no field of the form can key: kept whole, never dropped.
 *
 * @param path      the data path the value is stored at, from the submission's root
 * @param value     the stored value, whole, a node of the result's own parsed tree; never JSON null
 * @param reason    why no field keys it
 * @param valueType the declared value type of the field the path resolves to, when it resolves to one that cannot key
 *                  it ({@link UnmappedReason#FIELD_ALREADY_HAS_VALUE}, {@link UnmappedReason#FIELD_WITHOUT_ID});
 *                  otherwise {@code null}: a value at a path no form version defines has no known type
 */
public record UnmappedValue(String path, JsonNode value, UnmappedReason reason, ValueType valueType) {

    public UnmappedValue {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(reason, "reason");
    }

    /** A value at a path that resolves to no field, so of no known type. */
    public UnmappedValue(String path, JsonNode value, UnmappedReason reason) {
        this(path, value, reason, null);
    }
}
