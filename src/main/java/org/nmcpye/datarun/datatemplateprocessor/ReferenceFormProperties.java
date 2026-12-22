package org.nmcpye.datarun.datatemplateprocessor;

import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Which apps receive the forms with a Reference (household list) field, under {@code datarun.reference}; in the
 * deployment's {@code .env} as {@code DATARUN_REFERENCE_MIN_REFERENCE_VERSION}, then the container recreated.
 * <p>
 * The wrapper type lets an empty value, which the compose files pass when the {@code .env} leaves the name out, keep
 * the default.
 */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "datarun.reference")
public class ReferenceFormProperties {

    /**
     * The lowest {@code referenceVersion} an app's assignments sync ({@code GET assignments/forms}) must ask with to
     * receive the Reference forms; a lower one gets its other forms only. App 6.1.2 asks with 1, app 6.1.3 with 2,
     * apps before 6.0.2 with none (0), which can never open them. Uploads are not affected: their route matches
     * {@code referenceVersion=1} exactly.
     */
    @Min(1)
    private Integer minReferenceVersion = 1;
}
