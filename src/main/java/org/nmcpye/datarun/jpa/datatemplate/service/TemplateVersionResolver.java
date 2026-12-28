package org.nmcpye.datarun.jpa.datatemplate.service;

import lombok.RequiredArgsConstructor;
import org.nmcpye.datarun.config.activation.ActivationSwitches;
import org.nmcpye.datarun.datatemplateelement.scannedcode.ScannedCodeCheckSwitch;
import org.nmcpye.datarun.jpa.datatemplate.TemplateVersionContext;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * Resolves the exact immutable template version used by runtime submission
 * processing. Generated ETL metadata is not part of this boundary. Its
 * scanned codes are checked on upload only while the scanned-code check is
 * on ({@link ScannedCodeCheckSwitch}), which is read once at startup, so a
 * cached version keeps the state it was resolved with.
 */
@Service
@RequiredArgsConstructor
public class TemplateVersionResolver {
    public static final String TEMPLATE_VERSION_CONTEXT_CACHE =
        "templateVersionContextByTemplateAndVersion";

    private final DataTemplateInstanceService templateInstanceService;
    private final ActivationSwitches switches;

    @Cacheable(cacheNames = TEMPLATE_VERSION_CONTEXT_CACHE)
    public TemplateVersionContext resolveByUid(
        String templateUid,
        String versionUid) {
        return new TemplateVersionContext(templateInstanceService
            .findByTemplateAndVersionUid(templateUid, versionUid)
            .orElseThrow(() -> versionNotFound(templateUid, versionUid)), scannedCodesChecked());
    }

    @Cacheable(cacheNames = TEMPLATE_VERSION_CONTEXT_CACHE)
    public TemplateVersionContext resolveByNumber(
        String templateUid,
        Integer versionNumber) {
        return new TemplateVersionContext(templateInstanceService
            .findByTemplateAndVersionNo(templateUid, versionNumber)
            .orElseThrow(() -> versionNotFound(templateUid, versionNumber)), scannedCodesChecked());
    }

    private boolean scannedCodesChecked() {
        return switches.isOn(ScannedCodeCheckSwitch.SCANNED_CODE_CHECK);
    }

    private static VersionNotFound versionNotFound(String templateUid, Object version) {
        return new VersionNotFound(templateUid, String.valueOf(version));
    }

    /**
     * The form version a submission was filled on is not on the server, so
     * sending it again cannot help. The upload answers it to the phone with
     * its code (E4128); the version is kept as the phone sent it.
     */
    public static final class VersionNotFound extends RuntimeException {

        private final String templateUid;
        private final String version;

        public VersionNotFound(String templateUid, String version) {
            super("Form version " + version + " of form " + templateUid + " is not on the server");
            this.templateUid = templateUid;
            this.version = version;
        }

        public String templateUid() {
            return templateUid;
        }

        public String version() {
            return version;
        }
    }
}
