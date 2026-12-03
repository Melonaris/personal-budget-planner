package ch.personalbudget;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Two jobs at once in one scenario, through the API. Demo data only. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("dev")
class MultiJobApiTest {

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

    private String json(MockHttpSession s, String url) throws Exception {
        return mvc.perform(get(url).session(s)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
    }

    private long baseId(MockHttpSession s) throws Exception {
        List<Number> ids = JsonPath.read(json(s, "/api/scenarios"), "$[?(@.isBase==true)].id");
        return ids.get(0).longValue();
    }

    private long mainEmployer(MockHttpSession s) throws Exception {
        return ((Number) JsonPath.read(json(s, "/api/employers"), "$[0].employer.id")).longValue();
    }

    private long copyScenario(MockHttpSession s, String name) throws Exception {
        String body = mvc.perform(post("/api/scenarios").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"%s\"}".formatted(name))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private int yearOf(MockHttpSession s, long scenario) throws Exception {
        return ((Number) JsonPath.read(json(s, "/api/scenarios/" + scenario), "$.scenario.year")).intValue();
    }

    /** A second employer with a monthly gross of 1000; settings for the year only if {@code withSettings}. */
    private long secondEmployer(MockHttpSession s, String name, int year, boolean withSettings) throws Exception {
        String created = mvc.perform(post("/api/employers").session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"%s\"}".formatted(name)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();
        if (withSettings) {
            mvc.perform(put("/api/employers/" + id + "/years/" + year).session(s).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"baseGrossMonthly":1000,"hasThirteenthSalary":false,"paymentsPerYear":12,"ahvRate":0.053,
                             "alvRate":0.011,"nbuRate":0.002425,"pkMonthly":0}""")).andExpect(status().isOk());
        }
        return id;
    }

    /** PUT with the scenario's own settings plus the list of further jobs. */
    private ResultActions setExtra(MockHttpSession s, long scenario, List<Long> extra) throws Exception {
        Map<String, Object> saved = JsonPath.read(json(s, "/api/scenarios/" + scenario), "$.scenario");
        Map<String, Object> body = new LinkedHashMap<>();
        for (String k : List.of("name", "employerId", "year", "municipalityId", "taxCivilStatus", "taxDenomination",
                "taxChildren", "taxPartnerIncome", "taxWealth", "safetyMargin", "homeofficeDays", "holidayWeeks",
                "savingsThreshold", "pillar3aYearly", "emergencyMonths", "emergencyBalance")) {
            body.put(k, saved.get(k));
        }
        body.put("extraEmployerIds", extra);
        return mvc.perform(put("/api/scenarios/" + scenario).session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(net.minidev.json.JSONValue.toJSONString(body)));
    }

    private double number(String json, String path) {
        return ((Number) JsonPath.read(json, path)).doubleValue();
    }

    @Test
    void aSecondJobAddsItsGrossAndDeductionsAndTaxIsLookedUpOnTheSum() throws Exception {
        MockHttpSession s = login();
        long base = baseId(s);
        String before = json(s, "/api/scenarios/" + base + "/calculation");
        long sc = copyScenario(s, "Zwei Jobs");
        long second = secondEmployer(s, "Zweitjob", yearOf(s, sc), true);
        setExtra(s, sc, List.of(second)).andExpect(status().isOk());

        String after = json(s, "/api/scenarios/" + sc + "/calculation");
        assertThat(number(after, "$.result.grossMonthly")).isCloseTo(number(before, "$.result.grossMonthly") + 1000, within(0.01));
        assertThat(number(after, "$.result.ahv")).isCloseTo(number(before, "$.result.ahv") + 53.0, within(0.01));
        assertThat(number(after, "$.result.alv")).isCloseTo(number(before, "$.result.alv") + 11.0, within(0.01));
        // 1000 * 0.002425 = 2.425 -> 2.45 (to 5 Rappen)
        assertThat(number(after, "$.result.nbu")).isCloseTo(number(before, "$.result.nbu") + 2.45, within(0.01));
        assertThat(number(after, "$.result.taxYearly")).isGreaterThan(number(before, "$.result.taxYearly"));
        assertThat(JsonPath.<List<Number>>read(json(s, "/api/scenarios/" + sc), "$.extraEmployerIds")).hasSize(1);
    }

    @Test
    void theJobListIsValidated() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Job Pruefung");
        long main = mainEmployer(s);
        long second = secondEmployer(s, "Zweitjob B", yearOf(s, sc), true);
        setExtra(s, sc, List.of(main)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("DUPLICATE_EMPLOYER"));
        setExtra(s, sc, List.of(second, second)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("DUPLICATE_EMPLOYER"));
        setExtra(s, sc, List.of(987654L)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("UNKNOWN_EMPLOYER"));
        setExtra(s, sc, List.of()).andExpect(status().isOk());
    }

    @Test
    void aJobWithoutSalaryForTheYearBlocksTheCalculation() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Job ohne Lohn");
        long second = secondEmployer(s, "Ohne Lohn", yearOf(s, sc), false);
        setExtra(s, sc, List.of(second)).andExpect(status().isOk());
        mvc.perform(get("/api/scenarios/" + sc + "/calculation").session(s))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.detail").value("NO_SALARY_SETTINGS"));
    }

    @Test
    void aCopyKeepsTheFurtherJobs() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Mit Zweitjob");
        long second = secondEmployer(s, "Zweitjob C", yearOf(s, sc), true);
        setExtra(s, sc, List.of(second)).andExpect(status().isOk());
        MvcResult copy = mvc.perform(post("/api/scenarios").session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Kopie Zweitjob\",\"copyFromId\":%d}".formatted(sc)))
                .andExpect(status().isCreated()).andReturn();
        long id = ((Number) JsonPath.read(copy.getResponse().getContentAsString(), "$.id")).longValue();
        List<Number> extra = JsonPath.read(json(s, "/api/scenarios/" + id), "$.extraEmployerIds");
        assertThat(extra).hasSize(1);
        assertThat(extra.get(0).longValue()).isEqualTo(second);
    }

    @Test
    void anUpdateWithoutTheJobListKeepsTheFurtherJobs() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Liste bleibt");
        long second = secondEmployer(s, "Zweitjob F", yearOf(s, sc), true);
        setExtra(s, sc, List.of(second)).andExpect(status().isOk());
        Map<String, Object> saved = JsonPath.read(json(s, "/api/scenarios/" + sc), "$.scenario");
        Map<String, Object> body = new LinkedHashMap<>();
        for (String k : List.of("name", "employerId", "year", "municipalityId", "taxCivilStatus", "taxDenomination",
                "taxChildren", "taxPartnerIncome", "taxWealth", "safetyMargin", "homeofficeDays", "holidayWeeks",
                "savingsThreshold", "pillar3aYearly", "emergencyMonths", "emergencyBalance")) {
            body.put(k, saved.get(k));
        }
        mvc.perform(put("/api/scenarios/" + sc).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(net.minidev.json.JSONValue.toJSONString(body))).andExpect(status().isOk());
        assertThat(JsonPath.<List<Number>>read(json(s, "/api/scenarios/" + sc), "$.extraEmployerIds")).hasSize(1);
        setExtra(s, sc, List.of()).andExpect(status().isOk());
        assertThat(JsonPath.<List<Number>>read(json(s, "/api/scenarios/" + sc), "$.extraEmployerIds")).isEmpty();
    }

    @Test
    void requiredGrossIsOnlyForASingleJob() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Benoetigter Lohn");
        long second = secondEmployer(s, "Zweitjob D", yearOf(s, sc), true);
        mvc.perform(get("/api/scenarios/" + sc + "/required-gross").session(s)).andExpect(status().isOk());
        setExtra(s, sc, List.of(second)).andExpect(status().isOk());
        mvc.perform(get("/api/scenarios/" + sc + "/required-gross").session(s))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("REQUIRED_GROSS_SINGLE_JOB"));
    }

    @Test
    void theWhatIfChangesTheChosenJobOnly() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Was waere wenn");
        long second = secondEmployer(s, "Zweitjob E", yearOf(s, sc), true);
        setExtra(s, sc, List.of(second)).andExpect(status().isOk());
        double mainGross = number(json(s, "/api/employers"), "$[0].years[0].baseGrossMonthly");

        // default: the main job gets the new gross, the second stays at 1000
        assertThat(number(json(s, "/api/scenarios/" + sc + "/what-if?gross=7000"), "$.result.grossMonthly"))
                .isCloseTo(7000 + 1000, within(0.01));
        // chosen job: the second one, the main job stays as saved
        assertThat(number(json(s, "/api/scenarios/" + sc + "/what-if?gross=2000&employerId=" + second),
                "$.result.grossMonthly")).isCloseTo(mainGross + 2000, within(0.01));
        mvc.perform(get("/api/scenarios/" + sc + "/what-if?gross=2000&employerId=987654").session(s))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("UNKNOWN_JOB"));
    }
}
