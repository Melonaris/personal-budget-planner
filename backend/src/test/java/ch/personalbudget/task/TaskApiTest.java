package ch.personalbudget.task;

import ch.personalbudget.seed.DemoSeeder;
import ch.personalbudget.TestLogin;
import jakarta.servlet.http.Cookie;
import ch.personalbudget.data.PeopleRepo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Task rules and the task list API. A fixed clock plays "today". */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("dev")
@Import(TaskApiTest.TestClock.class)
class TaskApiTest {

    static class MutableClock extends Clock {
        private volatile Instant now = Instant.parse("2026-12-30T10:00:00Z");

        void setDate(String date) {
            now = LocalDate.parse(date).atTime(10, 0).toInstant(ZoneOffset.UTC);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @TestConfiguration
    static class TestClock {
        @Bean
        @Primary
        MutableClock taskTestClock() {
            return new MutableClock();
        }
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    MockMvc mvc;
    @Autowired
    MutableClock clock;
    @Autowired
    TaskService tasks;
    @Autowired
    PeopleRepo people;
    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void reset() {
        jdbc.sql("delete from task").update();
        // the demo user "was created" long ago, so no year is skipped; without the demo birthday there is no
        // deduction check next to the year-end task these tests look at
        jdbc.sql("update app_user set created_at = timestamp with time zone '2020-01-01 00:00:00+00', birthday = null "
                        + "where username=:u")
                .param("u", DemoSeeder.USERNAME).update();
    }

    private Cookie login() throws Exception {
        return TestLogin.demo(mvc);
    }

    private long firstOpenId(Cookie s) throws Exception {
        String body = mvc.perform(get("/api/tasks").cookie(s)).andReturn().getResponse().getContentAsString();
        Matcher m = Pattern.compile("\"open\":\\[\\{\"id\":(\\d+)").matcher(body);
        assertThat(m.find()).as(body).isTrue();
        return Long.parseLong(m.group(1));
    }

    // ---- the year-end rule (no database) ----

    private static final YearEndCheckRule RULE = new YearEndCheckRule();
    private static final LocalDate LONG_AGO = LocalDate.of(2020, 1, 1);

    @Test
    void ruleHasNoTaskBeforeThe31stOfDecember() {
        assertThat(RULE.wanted(LocalDate.of(2026, 12, 30), LONG_AGO, null)).extracting(TaskRule.Wanted::year)
                .containsExactly(2025);
        assertThat(RULE.wanted(LocalDate.of(2026, 6, 1), LONG_AGO, null)).extracting(TaskRule.Wanted::year)
                .containsExactly(2025);
    }

    @Test
    void ruleHasTheTaskOnThe31stOfDecember() {
        List<TaskRule.Wanted> w = RULE.wanted(LocalDate.of(2026, 12, 31), LONG_AGO, null);
        assertThat(w).extracting(TaskRule.Wanted::year).containsExactly(2025, 2026);
        assertThat(w.get(1).dueOn()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(w.get(1).kind()).isEqualTo("YEAR_END_CHECK");
    }

    @Test
    void ruleStillGivesLastYearsTaskAfterTheNewYearStarted() {
        assertThat(RULE.wanted(LocalDate.of(2027, 1, 15), LONG_AGO, null)).extracting(TaskRule.Wanted::year)
                .containsExactly(2026);
    }

    @Test
    void ruleSkipsYearsBeforeTheUserExisted() {
        assertThat(RULE.wanted(LocalDate.of(2027, 1, 15), LocalDate.of(2027, 1, 10), null)).isEmpty();
        assertThat(RULE.wanted(LocalDate.of(2026, 12, 31), LocalDate.of(2026, 12, 31), null))
                .extracting(TaskRule.Wanted::year).containsExactly(2026);
    }

    // ---- the list ----

    @Test
    void theTaskShowsUpOnThe31stAndNotBefore() throws Exception {
        Cookie s = login();
        clock.setDate("2026-12-30");
        s = login();   // the session of the earlier day has expired
        // 2025's task was missed too (the app is new in this test), so look at 2026 only
        mvc.perform(get("/api/tasks").cookie(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.open[?(@.year == 2026)]").isEmpty());
        clock.setDate("2026-12-31");
        s = login();   // the session of the earlier day has expired
        mvc.perform(get("/api/tasks").cookie(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.open[?(@.year == 2026 && @.kind == 'YEAR_END_CHECK')]").isNotEmpty())
                .andExpect(jsonPath("$.open[?(@.year == 2026)].dueOn").value("2026-12-31"));
    }

    @Test
    void listingAgainOrRunningTheSchedulerNeverCreatesDuplicates() throws Exception {
        Cookie s = login();
        clock.setDate("2026-12-31");
        s = login();   // the session of the earlier day has expired
        mvc.perform(get("/api/tasks").cookie(s));
        mvc.perform(get("/api/tasks").cookie(s));
        tasks.ensureDueForAll();
        mvc.perform(get("/api/tasks").cookie(s)).andExpect(jsonPath("$.open[?(@.year == 2026)]").value(
                org.hamcrest.Matchers.hasSize(1)));
    }

    @Test
    void doneMovesToTheDoneListStaysDoneAndCanBeReopened() throws Exception {
        Cookie s = login();
        clock.setDate("2026-12-31");
        s = login();   // the session of the earlier day has expired
        long id = firstOpenId(s);
        mvc.perform(post("/api/tasks/" + id + "/done").cookie(s).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.doneAt").isNotEmpty());
        mvc.perform(get("/api/tasks").cookie(s))
                .andExpect(jsonPath("$.done[?(@.id == " + id + ")]").isNotEmpty())
                .andExpect(jsonPath("$.open[?(@.id == " + id + ")]").isEmpty());
        // a new day does not bring a done task back
        clock.setDate("2027-01-02");
        s = login();   // the session of the earlier day has expired
        mvc.perform(get("/api/tasks").cookie(s)).andExpect(jsonPath("$.open[?(@.id == " + id + ")]").isEmpty());
        mvc.perform(post("/api/tasks/" + id + "/reopen").cookie(s).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.doneAt").doesNotExist());
        mvc.perform(get("/api/tasks").cookie(s)).andExpect(jsonPath("$.open[?(@.id == " + id + ")]").isNotEmpty());
    }

    @Test
    void aScenarioThatFollowsTheCurrentYearMovesOnWithTheNewYear() throws Exception {
        Cookie s = login();
        clock.setDate("2026-12-31");
        s = login();   // the session of the earlier day has expired
        String body = """
                {"name":"Laufend","settings":{"name":"Laufend","year":2020,"yearFollowsCurrent":true,
                 "taxCivilStatus":"LEDIG","taxDenomination":"KONFESSIONSLOS","taxChildren":0,"safetyMargin":0.03,
                 "homeofficeDays":0,"holidayWeeks":5,"savingsThreshold":0.2,"pillar3aYearly":0,"emergencyMonths":6,
                 "emergencyBalance":0}}""";
        String created = mvc.perform(post("/api/scenarios").cookie(s).with(csrf())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Matcher m = Pattern.compile("\\d+").matcher(created);
        m.find();
        String url = "/api/scenarios/" + m.group();
        mvc.perform(get(url).cookie(s)).andExpect(jsonPath("$.scenario.year").value(2026));
        clock.setDate("2027-01-02");
        s = login();   // the session of the earlier day has expired
        mvc.perform(get(url).cookie(s)).andExpect(jsonPath("$.scenario.year").value(2027));
    }

    @Test
    void aTaskOfAnotherUserIsNotFound() throws Exception {
        Cookie s = login();
        clock.setDate("2026-12-31");
        s = login();   // the session of the earlier day has expired
        long other = people.insertUser("task-other-user");
        tasks.ensureDue(other);
        long otherTask = jdbc.sql("select id from task where user_id=:u limit 1").param("u", other)
                .query(Long.class).single();
        mvc.perform(post("/api/tasks/" + otherTask + "/done").cookie(s).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void theTaskListNeedsALogin() throws Exception {
        mvc.perform(get("/api/tasks")).andExpect(status().isUnauthorized());
    }
}
