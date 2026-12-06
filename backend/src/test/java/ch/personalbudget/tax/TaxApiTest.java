package ch.personalbudget.tax;

import ch.personalbudget.TestLogin;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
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
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    MockMvc mvc;

    private Cookie login() throws Exception {
        return TestLogin.demo(mvc);
    }

    private long baseId(Cookie s) throws Exception {
        String body = mvc.perform(get("/api/scenarios").cookie(s)).andReturn().getResponse().getContentAsString();
        Matcher m = Pattern.compile("\"id\":(\\d+),\"isBase\":true").matcher(body);
        m.find();
        return Long.parseLong(m.group(1));
    }

    private void saveBirthday(Cookie s, String json) throws Exception {
        mvc.perform(put("/api/settings").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json)).andExpect(status().isOk());
    }

    @Test
    void theTableOfUnsavedTaxInputsCanBePreviewed() throws Exception {
        Cookie s = login();
        long id = baseId(s);
        String detail = mvc.perform(get("/api/scenarios/" + id).cookie(s)).andReturn().getResponse()
                .getContentAsString();
        Matcher m = Pattern.compile("\"municipalityId\":(\\d+)").matcher(detail);
        m.find();
        String body = """
                {"municipalityId":%s,"year":2026,"taxCivilStatus":"LEDIG","taxDenomination":"KONFESSIONSLOS",
                 "taxChildren":0}""";
        mvc.perform(post("/api/scenarios/" + id + "/tax-table/preview").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted(m.group(1))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows").isArray());
        mvc.perform(post("/api/scenarios/" + id + "/tax-table/preview").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted("999999")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theStatusOfUnsavedTaxInputsSaysWhetherTheyWillBeFetched() throws Exception {
        Cookie s = login();
        long id = baseId(s);
        String detail = mvc.perform(get("/api/scenarios/" + id).cookie(s)).andReturn().getResponse()
                .getContentAsString();
        Matcher m = Pattern.compile("\"municipalityId\":(\\d+)").matcher(detail);
        m.find();
        String body = """
                {"municipalityId":%s,"year":%d,"taxCivilStatus":"LEDIG","taxDenomination":"KONFESSIONSLOS",
                 "taxChildren":0}""";
        // a year no scenario uses: nothing there and nothing will fetch it before saving
        mvc.perform(post("/api/scenarios/" + id + "/tax-status/preview").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted(m.group(1), 2031)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fetched").value(0))
                .andExpect(jsonPath("$.needed").value(31)).andExpect(jsonPath("$.planned").value(false))
                .andExpect(jsonPath("$.loading").value(false)).andExpect(jsonPath("$.queuePosition").doesNotExist());
        mvc.perform(post("/api/scenarios/" + id + "/tax-status/preview").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted("999999", 2031)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theStatusTellsAboutTheWealthTableToo() throws Exception {
        Cookie s = login();
        long id = baseId(s);
        mvc.perform(get("/api/scenarios/" + id + "/tax-status").cookie(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.wealthTable.state").value("OK"))
                .andExpect(jsonPath("$.wealthTable.needed").value(30))
                .andExpect(jsonPath("$.wealthTable.loading").value(false));
        String detail = mvc.perform(get("/api/scenarios/" + id).cookie(s)).andReturn().getResponse()
                .getContentAsString();
        Matcher m = Pattern.compile("\"municipalityId\":(\\d+)").matcher(detail);
        m.find();
        // a household without any wealth table: missing, nothing fetched yet and not planned, so no place in a queue
        String body = """
                {"municipalityId":%s,"year":2026,"taxCivilStatus":"VERHEIRATET","taxDenomination":"REFORMIERT",
                 "taxChildren":3}""".formatted(m.group(1));
        mvc.perform(post("/api/scenarios/" + id + "/tax-status/preview").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.wealthTable.state").value("MISSING"))
                .andExpect(jsonPath("$.wealthTable.fetched").value(0))
                .andExpect(jsonPath("$.wealthTable.needed").value(30))
                .andExpect(jsonPath("$.wealthTable.queuePosition").doesNotExist())
                .andExpect(jsonPath("$.pausedUntil").doesNotExist());
    }

    @Test
    void theTaxEndpointsNeedALogin() throws Exception {
        mvc.perform(get("/api/settings")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/wealth/2026")).andExpect(status().isUnauthorized());
    }

    @Test
    void theBirthdayIsSavedAndCanBeCleared() throws Exception {
        Cookie s = login();
        saveBirthday(s, "{\"birthday\":\"1999-05-05\"}");
        mvc.perform(get("/api/settings").cookie(s)).andExpect(jsonPath("$.birthday").value("1999-05-05"));
        saveBirthday(s, "{\"birthday\":null}");
        mvc.perform(get("/api/settings").cookie(s)).andExpect(jsonPath("$.birthday").doesNotExist());
    }

    @Test
    void aBirthdayInTheFutureOrBefore1900IsRefused() throws Exception {
        Cookie s = login();
        for (String bad : new String[]{"2999-01-01", "1850-01-01"}) {
            mvc.perform(put("/api/settings").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"birthday\":\"" + bad + "\"}")).andExpect(status().isBadRequest());
        }
    }

    @Test
    void theStatusShowsOkOrAnEstimateWhenTheProfileChanges() throws Exception {
        Cookie s = login();
        long id = baseId(s);
        // the demo birthday, which the demo table was seeded with (other tests change it)
        String seeded = "{\"birthday\":\"1990-05-15\"}";
        saveBirthday(s, seeded);
        mvc.perform(get("/api/scenarios/" + id + "/tax-status").cookie(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("OK"));
        // another birthday changes the profile: the demo table of 2026 now serves as an estimate
        saveBirthday(s, "{\"birthday\":\"1999-05-05\"}");
        try {
            mvc.perform(get("/api/scenarios/" + id + "/tax-status").cookie(s))
                    .andExpect(jsonPath("$.state").value("ESTIMATE"))
                    .andExpect(jsonPath("$.estimatedFrom").value(2026))
                    .andExpect(jsonPath("$.age").value(27))
                    .andExpect(jsonPath("$.needed").value(31));
            mvc.perform(get("/api/scenarios/" + id + "/calculation").cookie(s)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.warnings[?(@ == 'TAX_ESTIMATED:2026')]").exists());
            mvc.perform(post("/api/scenarios/" + id + "/tax-status/retry").cookie(s).with(csrf()))
                    .andExpect(status().isAccepted());
        } finally {
            saveBirthday(s, seeded);
        }
    }

    @Test
    void theStatusOfAnUnknownScenarioIs404() throws Exception {
        mvc.perform(get("/api/scenarios/999999/tax-status").cookie(login())).andExpect(status().isNotFound());
    }
}
