package org.nmcpye.datarun.jpa.datatemplate.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.jpa.datatemplate.TemplateVersionContext;
import org.nmcpye.datarun.jpa.datatemplate.dto.DataTemplateInstanceDto;

import java.util.Map;
import java.util.Optional;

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
        resolver = new TemplateVersionResolver(templateService);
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
