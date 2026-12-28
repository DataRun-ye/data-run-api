package org.nmcpye.datarun.datatemplateprocessor.validation.validators;

/**
 * A scanned-code field's settings refused at publish, in words that name the setting and the fix.
 */
public record ScanSettingsError(String message) implements TemplateValidationError {
    @Override
    public String toString() {
        return """
            Scan Settings Error:
              - message: %s
            """.formatted(message);
    }
}
