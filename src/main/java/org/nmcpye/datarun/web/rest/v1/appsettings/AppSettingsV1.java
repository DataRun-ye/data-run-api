package org.nmcpye.datarun.web.rest.v1.appsettings;

import org.nmcpye.datarun.web.rest.v1.appsettings.AppSettingsProperties.Home;

/**
 * The answer of {@code GET /api/v1/appSettings}: the app's contract, names and types as data-run-mobile reads them
 * ({@code docs/agent-context/03-config-fetching.md}, "Server-Named Settings"). The server names every setting, so
 * the object is its whole statement; a new name comes with the app feature that reads it.
 */
public record AppSettingsV1(
    boolean moveSplit,
    boolean startConfirmation,
    Home home,
    int syncIntervalHours,
    boolean share,
    boolean backgroundSync) {

    static AppSettingsV1 from(AppSettingsProperties settings) {
        return new AppSettingsV1(
            settings.getMoveSplit(),
            settings.getStartConfirmation(),
            settings.getHome(),
            settings.getSyncIntervalHours(),
            settings.getShare(),
            settings.getBackgroundSync());
    }
}
