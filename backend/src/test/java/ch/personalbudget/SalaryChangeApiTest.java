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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Salary-change log and what-if calculation through the API. Demo data only. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("dev")
class SalaryChangeApiTest {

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

    private long employerId(MockHttpSession s) throws Exception {
        return ((Number) JsonPath.read(json(s, "/api/employers"), "$[0].employer.id")).longValue();
    }

    private long baseScenarioId(MockHttpSession s) throws Exception {
        List<Number> ids = JsonPath.read(json(s, "/api/scenarios"), "$[?(@.isBase==true)].id");
        return ids.get(0).longValue();
    }

    private long createChange(MockHttpSession s, String employer, String date, String gross) throws Exception {
        String body = mvc.perform(post("/api/salary-changes").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employerId\":%s,\"effectiveOn\":\"%s\",\"grossMonthly\":%s}"
                                .formatted(employer, date, gross)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    // ---- the log ----

    @Test
    void logIsSortedByDateAndShowsTheChange() throws Exception {
        MockHttpSession s = login();
        String emp = String.valueOf(employerId(s));
        // far-away dates so they sort after any other test data of this class
        createChange(s, emp, "2090-01-01", "6000");
        createChange(s, emp, "2091-01-01", "6300");

        String list = json(s, "/api/salary-changes");
        List<String> dates = JsonPath.read(list, "$[?(@.change.effectiveOn>='2090-01-01')].change.effectiveOn");
        assertThat(dates).containsSubsequence("2090-01-01", "2091-01-01");
        List<Number> percent = JsonPath.read(list, "$[?(@.change.effectiveOn=='2091-01-01')].changePercent");
        assertThat(percent.get(0).doubleValue()).isEqualTo(5.0);
        List<Number> chf = JsonPath.read(list, "$[?(@.change.effectiveOn=='2091-01-01')].changeChf");
        assertThat(chf.get(0).doubleValue()).isEqualTo(300.0);
    }

    @Test
    void anEntryCanBeEditedAndDeleted() throws Exception {
        MockHttpSession s = login();
        long id = createChange(s, String.valueOf(employerId(s)), "2092-03-01", "4000");
        mvc.perform(put("/api/salary-changes/" + id).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employerId\":%d,\"effectiveOn\":\"2092-04-01\",\"grossMonthly\":4100}".formatted(employerId(s))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.effectiveOn").value("2092-04-01"))
                .andExpect(jsonPath("$.grossMonthly").value(4100.00));
        mvc.perform(delete("/api/salary-changes/" + id).session(s).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(delete("/api/salary-changes/" + id).session(s).with(csrf())).andExpect(status().isNotFound());
    }

    @Test
    void anEntryCanCarryAPositionAndAType() throws Exception {
        MockHttpSession s = login();
        long emp = employerId(s);
        String body = "{\"employerId\":%d,\"effectiveOn\":\"2093-01-01\",\"grossMonthly\":7000,%s}";
        String created = mvc.perform(post("/api/salary-changes").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(emp, "\"position\":\" Senior Developer \",\"changeType\":\"PROMOTION\"")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.position").value("Senior Developer"))
                .andExpect(jsonPath("$.changeType").value("PROMOTION"))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();
        // a promotion or demotion needs a position, a blank one is none
        for (String type : new String[] {"PROMOTION", "DEMOTION"}) {
            mvc.perform(put("/api/salary-changes/" + id).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(body.formatted(emp, "\"position\":\"  \",\"changeType\":\"" + type + "\"")))
                    .andExpect(status().isBadRequest());
        }
        // a raise or cut has no position
        for (String type : new String[] {"RAISE", "CUT"}) {
            mvc.perform(put("/api/salary-changes/" + id).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(body.formatted(emp, "\"position\":\"Lead\",\"changeType\":\"" + type + "\"")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.changeType").value(type))
                    .andExpect(jsonPath("$.position").doesNotExist());
        }
        // the type itself is optional
        mvc.perform(put("/api/salary-changes/" + id).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(emp, "\"changeType\":null")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.changeType").doesNotExist());
        mvc.perform(put("/api/salary-changes/" + id).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(emp, "\"changeType\":\"OTHER\"")))
                .andExpect(status().isBadRequest());
        mvc.perform(delete("/api/salary-changes/" + id).session(s).with(csrf())).andExpect(status().isNoContent());
    }

    @Test
    void invalidEntriesAreRejected() throws Exception {
        MockHttpSession s = login();
        mvc.perform(post("/api/salary-changes").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employerId\":%d,\"effectiveOn\":\"2090-01-01\",\"grossMonthly\":0}".formatted(employerId(s))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/salary-changes").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employerId\":999999,\"effectiveOn\":\"2090-01-01\",\"grossMonthly\":5000}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("UNKNOWN_EMPLOYER"));
        // an entry needs an employer
        mvc.perform(post("/api/salary-changes").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employerId\":null,\"effectiveOn\":\"2090-01-01\",\"grossMonthly\":5000}"))
                .andExpect(status().isBadRequest());
        // a change before the entry date is not a raise: the start salary is edited on the employer
        mvc.perform(post("/api/salary-changes").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employerId\":%d,\"effectiveOn\":\"2010-01-01\",\"grossMonthly\":5000}"
                                .formatted(employerId(s))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("CHANGE_BEFORE_START"));
    }

    @Test
    void theStartSalaryIsTheFirstEntryOfTheHistory() throws Exception {
        MockHttpSession s = login();
        String list = json(s, "/api/salary-changes");
        List<Boolean> starts = JsonPath.read(list, "$[?(@.start==true)].start");
        assertThat(starts).isNotEmpty();
        List<Number> ids = JsonPath.read(list, "$[?(@.start==true)].change.id");
        assertThat(ids.get(0).longValue()).isZero();
        // the demo employer starts with 6000 on 1 January 2026
        List<Number> gross = JsonPath.read(list, "$[?(@.start==true && @.change.effectiveOn=='2026-01-01')].change.grossMonthly");
        assertThat(gross.get(0).doubleValue()).isEqualTo(6000.0);
    }

    @Test
    void theLogNeedsALogin() throws Exception {
        mvc.perform(get("/api/salary-changes")).andExpect(status().isUnauthorized());
    }

    // ---- what if ----

    @Test
    void whatIfWithTheCurrentGrossGivesTheSameResultAsTheBudget() throws Exception {
        MockHttpSession s = login();
        long sc = baseScenarioId(s);
        double current = ((Number) JsonPath.read(json(s, "/api/scenarios/" + sc + "/calculation"),
                "$.result.disposable")).doubleValue();
        double whatIf = ((Number) JsonPath.read(json(s, "/api/scenarios/" + sc + "/what-if?gross=6000"),
                "$.result.disposable")).doubleValue();
        assertThat(whatIf).isCloseTo(current, within(0.0001));
    }

    @Test
    void whatIfWithMoreGrossGivesMoreNetAndSurplusAndSavesNothing() throws Exception {
        MockHttpSession s = login();
        long sc = baseScenarioId(s);
        String before = json(s, "/api/scenarios/" + sc + "/calculation");
        String raised = json(s, "/api/scenarios/" + sc + "/what-if?gross=7000");

        assertThat(((Number) JsonPath.read(raised, "$.result.grossMonthly")).doubleValue()).isEqualTo(7000.0);
        assertThat(((Number) JsonPath.read(raised, "$.result.net")).doubleValue())
                .isGreaterThan(((Number) JsonPath.read(before, "$.result.net")).doubleValue());
        assertThat(((Number) JsonPath.read(raised, "$.result.surplus")).doubleValue())
                .isGreaterThan(((Number) JsonPath.read(before, "$.result.surplus")).doubleValue());
        // the saved budget is untouched
        assertThat(json(s, "/api/scenarios/" + sc + "/calculation")).isEqualTo(before);
    }

    @Test
    void whatIfRejectsAGrossThatIsNotPositive() throws Exception {
        MockHttpSession s = login();
        long sc = baseScenarioId(s);
        mvc.perform(get("/api/scenarios/" + sc + "/what-if?gross=0").session(s))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("INVALID_GROSS"));
    }

    @Test
    void whatIfOnSomeoneElsesOrUnknownScenarioIsNotFound() throws Exception {
        MockHttpSession s = login();
        mvc.perform(get("/api/scenarios/999999/what-if?gross=6000").session(s)).andExpect(status().isNotFound());
    }
}
