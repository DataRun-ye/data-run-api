package org.nmcpye.datarun.web.rest.v1.appsettings;

import lombok.extern.slf4j.Slf4j;
import org.nmcpye.datarun.web.rest.common.ApiVersion;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/appSettings}: the settings the server names for the app (6.1.3 and later), read first in each
 * sync run. Authenticated, as every route of the sync; the answer is the same for every account. Servers before
 * 6.5.13 answer 404, which the app reads as its own defaults.
 */
@Slf4j
@RestController
@RequestMapping(ApiVersion.API_V1)
@EnableConfigurationProperties(AppSettingsProperties.class)
public class AppSettingsResource {

    private final AppSettingsV1 settings;

    public AppSettingsResource(AppSettingsProperties settings) {
        this.settings = AppSettingsV1.from(settings);
        log.info("App settings: {}", this.settings);
    }

    @GetMapping("/appSettings")
    public AppSettingsV1 getAppSettings() {
        return settings;
    }
}
