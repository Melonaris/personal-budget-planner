package ch.personalbudget.tax;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Birthday, wealth override and tax status through the HTTP API (demo data only; the ESTV is switched off). */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("dev")
class TaxApiTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    MockMvc mvc;
    @Value("${app.demo.username}")
    String demoUser;
    @Value("${app.demo.password}")
    String demoPassword;

    private MockHttpSession login() throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(demoUser, demoPassword))).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private long baseId(MockHttpSession s) throws Exception {
        String body = mvc.perform(get("/api/scenarios").session(s)).andReturn().getResponse().getContentAsString();
        Matcher m = Pattern.compile("\"id\":(\\d+),\"userId\":\\d+,\"isBase\":true").matcher(body);
        m.find();
        return Long.parseLong(m.group(1));
    }

    private void saveBirthday(MockHttpSession s, String json) throws Exception {
        mvc.perform(put("/api/settings").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json)).andExpect(status().isOk());
    }

    @Test
    void theTableOfUnsavedTaxInputsCanBePreviewed() throws Exception {
        MockHttpSession s = login();
        long id = baseId(s);
        String detail = mvc.perform(get("/api/scenarios/" + id).session(s)).andReturn().getResponse()
                .getContentAsString();
        Matcher m = Pattern.compile("\"municipalityId\":(\\d+)").matcher(detail);
        m.find();
        String body = """
                {"municipalityId":%s,"year":2026,"taxCivilStatus":"LEDIG","taxDenomination":"KONFESSIONSLOS",
                 "taxChildren":0}""";
        mvc.perform(post("/api/scenarios/" + id + "/tax-table/preview").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted(m.group(1))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows").isArray());
        mvc.perform(post("/api/scenarios/" + id + "/tax-table/preview").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted("999999")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theStatusOfUnsavedTaxInputsSaysWhetherTheyWillBeFetched() throws Exception {
        MockHttpSession s = login();
        long id = baseId(s);
        String detail = mvc.perform(get("/api/scenarios/" + id).session(s)).andReturn().getResponse()
                .getContentAsString();
        Matcher m = Pattern.compile("\"municipalityId\":(\\d+)").matcher(detail);
        m.find();
        String body = """
                {"municipalityId":%s,"year":%d,"taxCivilStatus":"LEDIG","taxDenomination":"KONFESSIONSLOS",
                 "taxChildren":0}""";
        // a year no scenario uses: nothing there and nothing will fetch it before saving
        mvc.perform(post("/api/scenarios/" + id + "/tax-status/preview").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted(m.group(1), 2031)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fetched").value(0))
                .andExpect(jsonPath("$.needed").value(31)).andExpect(jsonPath("$.planned").value(false))
                .andExpect(jsonPath("$.loading").value(false)).andExpect(jsonPath("$.queued").value(false));
        mvc.perform(post("/api/scenarios/" + id + "/tax-status/preview").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted("999999", 2031)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theTaxEndpointsNeedALogin() throws Exception {
        mvc.perform(get("/api/settings")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/wealth/2026")).andExpect(status().isUnauthorized());
    }

    @Test
    void theBirthdayIsSavedAndCanBeCleared() throws Exception {
        MockHttpSession s = login();
        saveBirthday(s, "{\"birthday\":\"1999-05-05\",\"splitItems\":false}");
        mvc.perform(get("/api/settings").session(s)).andExpect(jsonPath("$.birthday").value("1999-05-05"));
        saveBirthday(s, "{\"birthday\":null,\"splitItems\":false}");
        mvc.perform(get("/api/settings").session(s)).andExpect(jsonPath("$.birthday").doesNotExist());
    }

    @Test
    void aBirthdayInTheFutureOrBefore1900IsRefused() throws Exception {
        MockHttpSession s = login();
        for (String bad : new String[]{"2999-01-01", "1850-01-01"}) {
            mvc.perform(put("/api/settings").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"birthday\":\"" + bad + "\"}")).andExpect(status().isBadRequest());
        }
    }

    @Test
    void theStatusShowsOkOrAnEstimateWhenTheProfileChanges() throws Exception {
        MockHttpSession s = login();
        long id = baseId(s);
        // the demo birthday, which the demo table was seeded with (other tests change it)
        String seeded = "{\"birthday\":\"1990-05-15\",\"splitItems\":false}";
        saveBirthday(s, seeded);
        mvc.perform(get("/api/scenarios/" + id + "/tax-status").session(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("OK"));
        // another birthday changes the profile: the demo table of 2026 now serves as an estimate
        saveBirthday(s, "{\"birthday\":\"1999-05-05\",\"splitItems\":false}");
        try {
            mvc.perform(get("/api/scenarios/" + id + "/tax-status").session(s))
                    .andExpect(jsonPath("$.state").value("ESTIMATE"))
                    .andExpect(jsonPath("$.estimatedFrom").value(2026))
                    .andExpect(jsonPath("$.age").value(27))
                    .andExpect(jsonPath("$.needed").value(31));
            mvc.perform(get("/api/scenarios/" + id + "/calculation").session(s)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.warnings[?(@ == 'TAX_ESTIMATED:2026')]").exists());
            mvc.perform(post("/api/scenarios/" + id + "/tax-status/retry").session(s).with(csrf()))
                    .andExpect(status().isAccepted());
        } finally {
            saveBirthday(s, seeded);
        }
    }

    @Test
    void theStatusOfAnUnknownScenarioIs404() throws Exception {
        mvc.perform(get("/api/scenarios/999999/tax-status").session(login())).andExpect(status().isNotFound());
    }
}
