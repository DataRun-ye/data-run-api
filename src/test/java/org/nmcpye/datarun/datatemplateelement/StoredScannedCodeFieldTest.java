package org.nmcpye.datarun.datatemplateelement;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.common.enumeration.ValueTypeRendering;
import org.nmcpye.datarun.datatemplateelement.enumeration.ValueType;
import org.nmcpye.datarun.datatemplateprocessor.postprocessors.AbstractFormElementHandler;
import org.nmcpye.datarun.jpa.dataelement.DataElement;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The scanned-code field as production stores it, after its dead settings ({@code gs1Enabled},
 * {@code scannedCodeProperties}) left the server: stored versions still read, keep their rendering, and are served
 * without the removed keys; a publish sets no rendering of its own.
 */
class StoredScannedCodeFieldTest {

    /** The field of {@code oHpNiSgUOT4} version 3, as production stores it (read 2026-12-28), its label shortened. */
    private static final String STORED = """
        {"id": "HUiJ4fqybHj", "code": "barcode", "name": "barcode", "path": "transactions.HUiJ4fqybHj",
         "type": "ScannedCode", "label": {"en": "barcode"}, "order": 1, "rules": [], "parent": "transactions",
         "readOnly": false, "isMeasure": true, "mandatory": true, "gs1Enabled": false, "isDimension": false,
         "showInSummary": false, "aggregationType": "DEFAULT", "valueTypeRendering": "BAR_CODE"}""";

    /** Hibernate's mapper for JSON columns when none is configured (JacksonJsonFormatMapper's default). */
    private static final ObjectMapper HIBERNATE = new ObjectMapper().findAndRegisterModules();

    @Test
    void aStoredVersionStillReadsAndKeepsItsRendering() throws Exception {
        FormDataElementConf field = HIBERNATE.readValue(STORED, FormDataElementConf.class);

        assertThat(field.getType()).isEqualTo(ValueType.ScannedCode);
        assertThat(field.getValueTypeRendering()).isEqualTo(ValueTypeRendering.BAR_CODE);
        assertThat(field.getMandatory()).isTrue();
    }

    @Test
    void aStoredVersionIsServedWithoutTheRemovedKeys() throws Exception {
        FormDataElementConf field = HIBERNATE.readValue(STORED, FormDataElementConf.class);

        JsonNode served = new ObjectMapper().valueToTree(field);

        assertThat(served.has("gs1Enabled")).isFalse();
        assertThat(served.has("scannedCodeProperties")).isFalse();
        assertThat(served.get("valueTypeRendering").asText()).isEqualTo("BAR_CODE");
    }

    @Test
    void aPayloadWithTheRemovedSettingsIsReadWithoutThem() throws Exception {
        String sent = STORED.replace("\"gs1Enabled\": false", """
            "gs1Enabled": true, "scannedCodeProperties": {"gtin": ["76402178"], "allowedItemTypes": ["00"]}""");

        JsonNode served = new ObjectMapper().valueToTree(HIBERNATE.readValue(sent, FormDataElementConf.class));

        assertThat(served.has("gs1Enabled")).isFalse();
        assertThat(served.has("scannedCodeProperties")).isFalse();
    }

    @Test
    void aPublishedScannedCodeFieldGetsNoRenderingOfItsOwn() {
        DataElement source = new DataElement();
        source.setUid("HUiJ4fqybHj");
        source.setName("barcode");
        source.setValueType(ValueType.ScannedCode);
        FormDataElementConf field = new FormDataElementConf();
        field.setId(source.getUid());
        field.setType(ValueType.ScannedCode);
        field.setValueTypeRendering(null);

        FormDataElementConf processed = AbstractFormElementHandler.processElement(field, source);

        assertThat(processed.getValueTypeRendering()).isNull();
    }
}
