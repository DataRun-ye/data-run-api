package org.nmcpye.datarun.web.rest.v1.appsettings;

import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The settings {@code GET /api/v1/appSettings} answers to the app (6.1.3 and later), under
 * {@code datarun.app-settings}; in the deployment's {@code .env} as {@code DATARUN_APP_SETTINGS_<NAME>}, then the
 * container recreated. Each default is the app's own (data-run-mobile {@code lib/core/settings/app_settings.dart}),
 * so nothing changes on a phone until a value is set. A value the app would not accept stops the start, naming the
 * setting, rather than being answered and silently read as the default on every phone.
 * <p>
 * The wrapper types let an empty value, which the compose files pass for a name the {@code .env} leaves out, keep
 * the default.
 */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "datarun.app-settings")
public class AppSettingsProperties {

    /** False hides a record's move and split. */
    private Boolean moveSplit = true;

    /** False makes a new record without the question that confirms its place. */
    private Boolean startConfirmation = true;

    /** What an activity opens on: its forms, or its place list over the home, as before app 6.1.3. */
    private Home home = Home.FORMS;

    /** The hours after a successful sync when the next is due, at app start or return to the foreground. */
    @Min(1)
    @Max(720)
    private Integer syncIntervalHours = 24;

    /** False hides the export of this phone's records (the summary's and the records table's share). */
    private Boolean share = true;

    /**
     * True: a due sync runs behind the screens. False: a sync due at app start opens the sync screen and blocks,
     * and the app's return from the background starts none.
     */
    private Boolean backgroundSync = true;

    /** The values of {@code home}, written in {@code .env} and answered as the app names them. */
    public enum Home {
        FORMS("forms"),
        PLACES("places");

        private final String appName;

        Home(String appName) {
            this.appName = appName;
        }

        @JsonValue
        public String appName() {
            return appName;
        }
    }
}
