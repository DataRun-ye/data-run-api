package org.nmcpye.datarun.web.rest.v1.appsettings;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What app 6.1.3 reads from {@code GET /api/v1/appSettings} (m@release/6.1.3
 * lib/core/settings/app_settings.dart:41-72; docs/agent-context/03-config-fetching.md, "Server-Named Settings"): one
 * JSON object; {@code moveSplit}, {@code startConfirmation}, {@code share} and {@code backgroundSync} as JSON
 * booleans, {@code home} as the text {@code forms} or {@code places}, {@code syncIntervalHours} as a whole number
 * from 1 to 720. A value of another type, or outside those, reads as that setting's default on the phone, so the
 * server would be ignored without an error: each must be what the reader takes. A name the app does not know is
 * ignored by it, so the server names no other: a new name comes with the app feature that reads it.
 */
final class AppSettingsContract {

    static final Set<String> NAMES =
        Set.of("moveSplit", "startConfirmation", "home", "syncIntervalHours", "share", "backgroundSync");

    private static final Set<String> SWITCHES = Set.of("moveSplit", "startConfirmation", "share", "backgroundSync");

    private AppSettingsContract() {
    }

    /** Fails unless the body is an object the app reads in full: every name, each in its type and range. */
    static void assertTheAppReadsAll(JsonNode body) {
        assertThat(body).as("the answer").isNotNull();
        assertThat(body.isObject()).as("the answer is a JSON object: %s", body).isTrue();

        List<String> names = new ArrayList<>();
        for (Iterator<String> it = body.fieldNames(); it.hasNext(); ) {
            names.add(it.next());
        }
        assertThat(names).as("the names").containsExactlyInAnyOrderElementsOf(NAMES);

        for (String name : SWITCHES) {
            assertThat(body.get(name).isBoolean()).as("%s is a JSON boolean: %s", name, body.get(name)).isTrue();
        }
        assertThat(body.get("home").isTextual()).as("home is text: %s", body.get("home")).isTrue();
        assertThat(body.get("home").asText()).isIn("forms", "places");
        JsonNode hours = body.get("syncIntervalHours");
        assertThat(hours.isIntegralNumber()).as("syncIntervalHours is a whole number: %s", hours).isTrue();
        assertThat(hours.asInt()).isBetween(1, 720);
    }
}
