package org.nmcpye.datarun.web.rest.v1.appsettings;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.web.rest.v1.appsettings.AppSettingsProperties.Home;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.web.rest.v1.appsettings.AppSettingsContract.assertTheAppReadsAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** The route answers the settings it is given, as the app reads them ({@link AppSettingsContract}). */
class AppSettingsResourceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode answer(AppSettingsProperties settings) throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AppSettingsResource(settings)).build();
        MvcResult result = mvc.perform(get("/api/v1/appSettings")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType()))
            .isEqualTo(MediaType.APPLICATION_JSON);
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    @Test
    void unsetTheAnswerIsTheAppsOwnDefaults() throws Exception {
        JsonNode body = answer(new AppSettingsProperties());

        assertTheAppReadsAll(body);
        assertThat(body).isEqualTo(JSON.readTree("""
            {"moveSplit": true, "startConfirmation": true, "home": "forms", "syncIntervalHours": 24,
             "share": true, "backgroundSync": true}"""));
    }

    @Test
    void eachValueSetIsAnswered() throws Exception {
        AppSettingsProperties settings = new AppSettingsProperties();
        settings.setMoveSplit(false);
        settings.setStartConfirmation(false);
        settings.setHome(Home.PLACES);
        settings.setSyncIntervalHours(720);
        settings.setShare(false);
        settings.setBackgroundSync(false);

        JsonNode body = answer(settings);

        assertTheAppReadsAll(body);
        assertThat(body).isEqualTo(JSON.readTree("""
            {"moveSplit": false, "startConfirmation": false, "home": "places", "syncIntervalHours": 720,
             "share": false, "backgroundSync": false}"""));
    }
}
