package ch.personalbudget;

import jakarta.servlet.http.Cookie;
import com.jayway.jsonpath.JsonPath;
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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Salary-change log through the API. Demo data only. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("dev")
class SalaryChangeApiTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    MockMvc mvc;

    private Cookie login() throws Exception {
        return TestLogin.demo(mvc);
    }

    private String json(Cookie s, String url) throws Exception {
        return mvc.perform(get(url).cookie(s)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
    }

    private long employerId(Cookie s) throws Exception {
        return ((Number) JsonPath.read(json(s, "/api/employers"), "$[0].employer.id")).longValue();
    }

    private long createChange(Cookie s, String employer, String date, String gross) throws Exception {
        String body = mvc.perform(post("/api/salary-changes").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employerId\":%s,\"effectiveOn\":\"%s\",\"grossMonthly\":%s}"
                                .formatted(employer, date, gross)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    // ---- the log ----

    @Test
    void logIsSortedByDateAndShowsTheChange() throws Exception {
        Cookie s = login();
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
        Cookie s = login();
        long id = createChange(s, String.valueOf(employerId(s)), "2092-03-01", "4000");
        mvc.perform(put("/api/salary-changes/" + id).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employerId\":%d,\"effectiveOn\":\"2092-04-01\",\"grossMonthly\":4100}".formatted(employerId(s))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.effectiveOn").value("2092-04-01"))
                .andExpect(jsonPath("$.grossMonthly").value(4100.00));
        mvc.perform(delete("/api/salary-changes/" + id).cookie(s).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(delete("/api/salary-changes/" + id).cookie(s).with(csrf())).andExpect(status().isNotFound());
    }

    @Test
    void anEntryCanCarryAPositionAndAType() throws Exception {
        Cookie s = login();
        long emp = employerId(s);
        String body = "{\"employerId\":%d,\"effectiveOn\":\"2093-01-01\",\"grossMonthly\":7000,%s}";
        String created = mvc.perform(post("/api/salary-changes").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(emp, "\"position\":\" Senior Developer \",\"changeType\":\"PROMOTION\"")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.position").value("Senior Developer"))
                .andExpect(jsonPath("$.changeType").value("PROMOTION"))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();
        // a promotion or demotion needs a position, a blank one is none
        for (String type : new String[] {"PROMOTION", "DEMOTION"}) {
            mvc.perform(put("/api/salary-changes/" + id).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(body.formatted(emp, "\"position\":\"  \",\"changeType\":\"" + type + "\"")))
                    .andExpect(status().isBadRequest());
        }
        // a raise or cut has no position
        for (String type : new String[] {"RAISE", "CUT"}) {
            mvc.perform(put("/api/salary-changes/" + id).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(body.formatted(emp, "\"position\":\"Lead\",\"changeType\":\"" + type + "\"")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.changeType").value(type))
                    .andExpect(jsonPath("$.position").doesNotExist());
        }
        // the type itself is optional
        mvc.perform(put("/api/salary-changes/" + id).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(emp, "\"changeType\":null")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.changeType").doesNotExist());
        mvc.perform(put("/api/salary-changes/" + id).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(emp, "\"changeType\":\"OTHER\"")))
                .andExpect(status().isBadRequest());
        mvc.perform(delete("/api/salary-changes/" + id).cookie(s).with(csrf())).andExpect(status().isNoContent());
    }

    @Test
    void aPensumChangeMustMoveThePensumInItsDirection() throws Exception {
        Cookie s = login();
        long emp = employerId(s);
        String body = "{\"employerId\":%d,\"effectiveOn\":\"%s\",\"grossMonthly\":4800,\"changeType\":\"%s\"%s}";
        // the demo employer starts at 100 %, a reduction to 80 % is fine
        String created = mvc.perform(post("/api/salary-changes").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(emp, "2094-01-01", "PENSUM_REDUCTION", ",\"employmentPercent\":80")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.employmentPercent").value(80.0))
                .andReturn().getResponse().getContentAsString();
        long reduction = ((Number) JsonPath.read(created, "$.id")).longValue();
        // 80 is no increase over 80, and a Pensum is needed
        mvc.perform(post("/api/salary-changes").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(emp, "2095-01-01", "PENSUM_INCREASE", ",\"employmentPercent\":80")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("PENSUM_NOT_HIGHER"));
        mvc.perform(post("/api/salary-changes").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(emp, "2095-01-01", "PENSUM_INCREASE", "")))
                .andExpect(status().isBadRequest());
        // before the reduction the Pensum was still 100, so a reduction to 90 there is fine, one to 100 is not
        mvc.perform(post("/api/salary-changes").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(emp, "2093-06-01", "PENSUM_REDUCTION", ",\"employmentPercent\":100")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("PENSUM_NOT_LOWER"));
        // back to 100 % later
        String up = mvc.perform(post("/api/salary-changes").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(emp, "2095-01-01", "PENSUM_INCREASE", ",\"employmentPercent\":100")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long increase = ((Number) JsonPath.read(up, "$.id")).longValue();
        // the log shows the Pensum that applies from each entry
        List<Number> shown = JsonPath.read(json(s, "/api/salary-changes"),
                "$[?(@.change.effectiveOn=='2095-01-01')].employmentPercent");
        assertThat(shown.get(0).doubleValue()).isEqualTo(100.0);
        // taking the reduction away would leave the increase without anything to increase
        mvc.perform(delete("/api/salary-changes/" + reduction).cookie(s).with(csrf()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("PENSUM_ORDER"));
        mvc.perform(delete("/api/salary-changes/" + increase).cookie(s).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(delete("/api/salary-changes/" + reduction).cookie(s).with(csrf())).andExpect(status().isNoContent());
    }

    @Test
    void invalidEntriesAreRejected() throws Exception {
        Cookie s = login();
        mvc.perform(post("/api/salary-changes").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employerId\":%d,\"effectiveOn\":\"2090-01-01\",\"grossMonthly\":0}".formatted(employerId(s))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/salary-changes").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employerId\":999999,\"effectiveOn\":\"2090-01-01\",\"grossMonthly\":5000}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("UNKNOWN_EMPLOYER"));
        // an entry needs an employer
        mvc.perform(post("/api/salary-changes").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employerId\":null,\"effectiveOn\":\"2090-01-01\",\"grossMonthly\":5000}"))
                .andExpect(status().isBadRequest());
        // a change before the entry date is not a raise: the start salary is edited on the employer
        mvc.perform(post("/api/salary-changes").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employerId\":%d,\"effectiveOn\":\"2010-01-01\",\"grossMonthly\":5000}"
                                .formatted(employerId(s))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("CHANGE_BEFORE_START"));
    }

    @Test
    void theStartSalaryIsTheFirstEntryOfTheHistory() throws Exception {
        Cookie s = login();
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


}
