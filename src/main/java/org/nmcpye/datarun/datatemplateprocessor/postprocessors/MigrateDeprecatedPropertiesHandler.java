package org.nmcpye.datarun.datatemplateprocessor.postprocessors;

import org.nmcpye.datarun.datatemplateelement.ElementValidationRule;
import org.nmcpye.datarun.datatemplateelement.FormDataElementConf;
import org.nmcpye.datarun.datatemplateelement.enumeration.RuleAction;

/**
 * Turns a field's legacy error rule into its validation rule, when the field has no constraint of its own.
 *
 * @author Hamza Assada 18/03/2025 (7amza.it@gmail.com)
 */
public class MigrateDeprecatedPropertiesHandler
    extends AbstractFormElementHandler<FormDataElementConf> {

    @Override
    protected FormDataElementConf handle(FormDataElementConf element) {
        final var errorRule = element.getRules().stream()
            .filter(r -> r.getAction() == RuleAction.Error)
            .findAny();
        if (element.getConstraint() == null && errorRule.isPresent()) {
            final var elementValidationRule = new ElementValidationRule()
                .setExpression(errorRule.get().getExpression())
                .setValidationMessage(errorRule.get().getMessage());
            element.setValidationRule(elementValidationRule);
        }

        return element;
    }
}
