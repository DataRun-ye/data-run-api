package org.nmcpye.datarun.jpa.datatemplate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.datatemplateelement.FormDataElementConf;
import org.nmcpye.datarun.datatemplateelement.enumeration.ValueType;
import org.nmcpye.datarun.datatemplateelement.scannedcode.ScanCheckSwitches;
import org.nmcpye.datarun.jpa.datatemplate.TemplateVersionContext;
import org.nmcpye.datarun.jpa.datatemplate.dto.DataTemplateInstanceDto;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TemplateVersionResolverTest {

    private DataTemplateInstanceService templateService;
    private TemplateVersionResolver resolver;
    private DataTemplateInstanceDto template;

    @BeforeEach
    void setUp() {
        templateService = mock(DataTemplateInstanceService.class);
        resolver = new TemplateVersionResolver(templateService, ScanCheckSwitches.notSet());
        template = mock(DataTemplateInstanceDto.class);
        when(template.getAllElementPathMap()).thenReturn(Map.of());
    }

    @Test
    void resolvesExactVersionUid() {
        when(templateService.findByTemplateAndVersionUid(
            "formUid0001",
            "version0001"))
            .thenReturn(Optional.of(template));

        TemplateVersionContext result = resolver.resolveByUid(
            "formUid0001",
            "version0001");

        assertSame(template, result.getTemplate());
        verify(templateService).findByTemplateAndVersionUid(
            "formUid0001",
            "version0001");
    }

    @Test
    void resolvesExactVersionNumber() {
        when(templateService.findByTemplateAndVersionNo("formUid0001", 3))
            .thenReturn(Optional.of(template));

        TemplateVersionContext result = resolver.resolveByNumber(
            "formUid0001",
            3);

        assertSame(template, result.getTemplate());
        verify(templateService).findByTemplateAndVersionNo("formUid0001", 3);
    }

    /**
     * A version's scanned codes are checked on upload only while the scanned-code check is on: off, as it is unless
     * set, every code is accepted as sent, a camera's raw output too, as apps before the scanned-code release store it.
     */
    @Test
    void scannedCodesAreCheckedOnlyWhileTheCheckIsOn() throws Exception {
        FormDataElementConf barcode = new FormDataElementConf();
        barcode.setId("scBarcode01");
        barcode.setName("barcode");
        barcode.setPath("barcode");
        barcode.setType(ValueType.ScannedCode);
        DataTemplateInstanceDto form = new DataTemplateInstanceDto("formUid0001", "version0001", 1, "receipt", null,
            null, null, List.of(barcode), List.of());
        when(templateService.findByTemplateAndVersionUid("formUid0001", "version0001")).thenReturn(Optional.of(form));
        JsonNode rawScan = new ObjectMapper().readTree("{\"barcode\": \"]C100069733253918768274\"}");

        TemplateVersionContext off = resolver.resolveByUid("formUid0001", "version0001");
        TemplateVersionContext on = new TemplateVersionResolver(templateService, ScanCheckSwitches.set(true))
            .resolveByUid("formUid0001", "version0001");

        assertThat(off.scannedCodeRefusal(rawScan, null)).isEmpty();
        assertThat(on.scannedCodeRefusal(rawScan, null)).hasValueSatisfying(refusal -> {
            assertThat(refusal.where()).isEqualTo("`barcode`");
            assertThat(refusal.reason()).startsWith("it is the code as the camera read it");
        });
    }

    /**
     * The resolver says which version of which form is missing, in its own terms; the upload answers it to the phone
     * with its code (E4128, SubmissionUploadsTest). A version number is kept as it is written, without grouping.
     */
    @Test
    void aMissingVersionNamesTheFormAndTheVersion() {
        when(templateService.findByTemplateAndVersionUid("formUid0001", "gone0000001"))
            .thenReturn(Optional.empty());
        when(templateService.findByTemplateAndVersionNo("formUid0001", 1234))
            .thenReturn(Optional.empty());

        TemplateVersionResolver.VersionNotFound byUid = assertThrows(TemplateVersionResolver.VersionNotFound.class,
            () -> resolver.resolveByUid("formUid0001", "gone0000001"));
        TemplateVersionResolver.VersionNotFound byNumber = assertThrows(TemplateVersionResolver.VersionNotFound.class,
            () -> resolver.resolveByNumber("formUid0001", 1234));

        assertEquals("formUid0001", byUid.templateUid());
        assertEquals("gone0000001", byUid.version());
        assertEquals("formUid0001", byNumber.templateUid());
        assertEquals("1234", byNumber.version());
        assertEquals("Form version gone0000001 of form formUid0001 is not on the server", byUid.getMessage());
    }
}
