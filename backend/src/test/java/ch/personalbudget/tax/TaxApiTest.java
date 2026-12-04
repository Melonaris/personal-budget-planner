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
    void theInvestmentOverrideIsPerYearAndCanBeRemoved() throws Exception {
        MockHttpSession s = login();
        mvc.perform(put("/api/wealth/2026/investment").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":25000}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.investmentOverride").value(25000))
                .andExpect(jsonPath("$.source").value("OVERRIDE"))
                .andExpect(jsonPath("$.rounded").value(25000))
                .andExpect(jsonPath("$.asOf").value("2025-12-31"));
        mvc.perform(get("/api/wealth/2027").session(s)).andExpect(jsonPath("$.investmentOverride").doesNotExist());
        mvc.perform(delete("/api/wealth/2026/investment").session(s).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.investmentOverride").doesNotExist())
                .andExpect(jsonPath("$.source").value("MANUAL"));
    }

    @Test
    void aNegativeOverrideIsRefused() throws Exception {
        mvc.perform(put("/api/wealth/2026/investment").session(login()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"value\":-1}")).andExpect(status().isBadRequest());
    }

    @Test
    void theStatusShowsOkOrAnEstimateWhenTheProfileChanges() throws Exception {
        MockHttpSession s = login();
        long id = baseId(s);
        saveBirthday(s, "{\"birthday\":null,\"splitItems\":false}");
        mvc.perform(get("/api/scenarios/" + id + "/tax-status").session(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("OK"));
        // a birthday changes the profile: the demo table of 2026 now serves as an estimate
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
            saveBirthday(s, "{\"birthday\":null,\"splitItems\":false}");
        }
    }

    @Test
    void theStatusOfAnUnknownScenarioIs404() throws Exception {
        mvc.perform(get("/api/scenarios/999999/tax-status").session(login())).andExpect(status().isNotFound());
    }
}
