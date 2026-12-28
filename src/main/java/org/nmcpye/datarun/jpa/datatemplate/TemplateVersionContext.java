package org.nmcpye.datarun.jpa.datatemplate;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.AccessLevel;
import lombok.Getter;
import org.nmcpye.datarun.datatemplateelement.AbstractElement;
import org.nmcpye.datarun.datatemplateelement.scannedcode.ScannedCodeCheck;
import org.nmcpye.datarun.datatemplateelement.scannedcode.ScannedCodeCheckSwitch;
import org.nmcpye.datarun.jpa.datatemplate.dto.DataTemplateInstanceDto;

import java.util.Map;
import java.util.Optional;

/**
 * Immutable runtime view of one published template version.
 */
@Getter
public final class TemplateVersionContext {
    private final DataTemplateInstanceDto template;
    private final Map<String, AbstractElement> elementsByPath;
    @Getter(AccessLevel.NONE)
    private final ScannedCodeCheck scannedCodes;

    /**
     * A scanned code its field does not accept.
     *
     * @param where  the field by name, with its row when it repeats, e.g. {@code `barcode` (row 3 of `transactions`)}
     * @param reason what is wrong and what to do, in plain words
     */
    public record ScannedCodeRefusal(String where, String reason) {
    }

    /**
     * @param scannedCodesChecked whether uploads check this version's scanned codes, as the scanned-code check's switch
     *                            says ({@link ScannedCodeCheckSwitch}); when not, every code is accepted as sent and none
     *                            is read
     */
    public TemplateVersionContext(DataTemplateInstanceDto template, boolean scannedCodesChecked) {
        this.template = template;
        this.elementsByPath = Map.copyOf(template.getAllElementPathMap());
        this.scannedCodes = scannedCodesChecked ? ScannedCodeCheck.forFields(template.getFields())
            : ScannedCodeCheck.NONE;
    }

    /**
     * The first new scanned code in a submission's form data that its field does not accept
     * ({@link ScannedCodeCheck}), or empty when this version's fields accept them all, or when scanned codes are not
     * checked.
     *
     * @param stored the form data of the stored copy of the same submission, whose codes at a field are not checked
     *               again there; null for a new submission
     */
    public Optional<ScannedCodeRefusal> scannedCodeRefusal(JsonNode formData, JsonNode stored) {
        return scannedCodes.firstRefusal(formData, stored)
            .map(refusal -> new ScannedCodeRefusal(refusal.where(), refusal.problem().message()));
    }
}
