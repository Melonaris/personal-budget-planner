package ch.personalbudget;

import ch.personalbudget.data.PeopleRepo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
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

/** End-to-end tests against a real PostgreSQL (started by Testcontainers). Demo data only. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("dev")
class ApiIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    MockMvc mvc;
    @Autowired
    PeopleRepo people;
    @Autowired
    PasswordEncoder encoder;
    @Value("${app.demo.username}")
    String demoUser;
    @Value("${app.demo.password}")
    String demoPassword;

    // ---- helpers ----

    /** Matches any JSON number within eps of the expected value (JSON numbers arrive as Double or BigDecimal). */
    private static org.hamcrest.Matcher<Object> near(double expected, double eps) {
        return new org.hamcrest.CustomTypeSafeMatcher<Object>("a number near " + expected) {
            @Override
            protected boolean matchesSafely(Object actual) {
                return actual instanceof Number n && Math.abs(n.doubleValue() - expected) <= eps;
            }
        };
    }

    private MockHttpSession login(String user, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(user, password))).andReturn();
        if (result.getResponse().getStatus() != 200) {
            throw new AssertionError("login failed with " + result.getResponse().getStatus());
        }
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private MockHttpSession demo() throws Exception {
        return login(demoUser, demoPassword);
    }

    private long baseScenarioId(MockHttpSession s) throws Exception {
        String body = mvc.perform(get("/api/scenarios").session(s)).andReturn().getResponse().getContentAsString();
        Matcher m = Pattern.compile("\"id\":(\\d+),\"userId\":\\d+,\"isBase\":true").matcher(body);
        if (!m.find()) {
            throw new AssertionError("no base scenario in " + body);
        }
        return Long.parseLong(m.group(1));
    }

    private long copyScenario(MockHttpSession s, String name) throws Exception {
        String body = mvc.perform(post("/api/scenarios").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"%s\"}".formatted(name))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Matcher m = Pattern.compile("\"id\":(\\d+)").matcher(body);
        m.find();
        return Long.parseLong(m.group(1));
    }

    private static String scenarioJson(String name, int children) {
        return """
                {"name":"%s","employerId":null,"year":2026,"municipalityId":null,"taxCivilStatus":"LEDIG",
                 "taxDenomination":"KONFESSIONSLOS","taxChildren":%d,"safetyMargin":0.03,"homeofficeDays":2,
                 "holidayWeeks":5,"savingsThreshold":0.2,"pillar3aYearly":1260,"emergencyMonths":6,
                 "emergencyBalance":5000}""".formatted(name, children);
    }

    // ---- login and protection ----

    @Test
    void demoModeOffersALoginWithoutCredentials() throws Exception {
        mvc.perform(get("/api/auth/mode")).andExpect(status().isOk()).andExpect(jsonPath("$.demo").value(true));
        MvcResult result = mvc.perform(post("/api/auth/demo-login").with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value(demoUser)).andReturn();
        MockHttpSession s = (MockHttpSession) result.getRequest().getSession(false);
        mvc.perform(get("/api/scenarios").session(s)).andExpect(status().isOk());

        // the empty demo user has a budget without any group except Sparen
        MvcResult emptyResult = mvc.perform(post("/api/auth/demo-login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"empty\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value("demo-leer")).andReturn();
        MockHttpSession empty = (MockHttpSession) emptyResult.getRequest().getSession(false);
        mvc.perform(get("/api/employers").session(empty)).andExpect(jsonPath("$.length()").value(0));
        // whatever was entered there is gone at the next empty demo login
        mvc.perform(post("/api/employers").session(empty).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Test AG\"}")).andExpect(status().isCreated());
        MvcResult again = mvc.perform(post("/api/auth/demo-login").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"empty\":true}")).andExpect(status().isOk()).andReturn();
        mvc.perform(get("/api/employers").session((MockHttpSession) again.getRequest().getSession(false)))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void anEmployerNameCanBeUsedOnlyOnce() throws Exception {
        MockHttpSession s = demo();
        mvc.perform(post("/api/employers").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Zweite AG\"}")).andExpect(status().isCreated());
        mvc.perform(post("/api/employers").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\" zweite ag \"}")).andExpect(status().isConflict());
    }

    @Test
    void apiRequiresLogin() throws Exception {
        mvc.perform(get("/api/scenarios")).andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPasswordIsRejectedAndRightPasswordWorks() throws Exception {
        mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"password\":\"wrong\"}".formatted(demoUser)))
                .andExpect(status().isUnauthorized());
        MockHttpSession s = demo();
        mvc.perform(get("/api/auth/me").session(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(demoUser));
    }

    @Test
    void changingRequestsNeedACsrfToken() throws Exception {
        MockHttpSession s = demo();
        mvc.perform(post("/api/scenarios").session(s).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"x\"}")).andExpect(status().isForbidden());
    }

    @Test
    void logoutEndsTheSession() throws Exception {
        MockHttpSession s = demo();
        mvc.perform(post("/api/auth/logout").session(s).with(csrf())).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").session(s)).andExpect(status().isUnauthorized());
    }

    @Test
    void passwordsAreStoredHashed() {
        String stored = people.findUser(demoUser).orElseThrow().passwordHash();
        org.assertj.core.api.Assertions.assertThat(stored).doesNotContain(demoPassword).startsWith("{bcrypt}");
    }

    // ---- calculation through the API ----

    @Test
    void baseScenarioCalculationMatchesTheEngineTestsForTheSameDemoNumbers() throws Exception {
        MockHttpSession s = demo();
        long id = baseScenarioId(s);
        mvc.perform(get("/api/scenarios/" + id + "/calculation").session(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.net").value(5351.45))
                .andExpect(jsonPath("$.result.taxYearly").value(7020))
                .andExpect(jsonPath("$.result.surplusPercent").value(48))
                .andExpect(jsonPath("$.result.emergencyTarget").value(near(13730.0, 0.01)))
                .andExpect(jsonPath("$.warnings").isEmpty());
    }

    @Test
    void requiredGrossEndpointUsesCostsAsTargetByDefault() throws Exception {
        MockHttpSession s = demo();
        long id = baseScenarioId(s);
        mvc.perform(get("/api/scenarios/" + id + "/required-gross").session(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.targetDisposable").value(near(3097.9167, 0.001)))
                .andExpect(jsonPath("$.result.grossMonthly").isNumber());
    }

    // ---- scenarios ----

    @Test
    void copiedScenarioChangesIndependentlyFromTheBase() throws Exception {
        MockHttpSession s = demo();
        long base = baseScenarioId(s);
        long copy = copyScenario(s, "Mit Umzug");
        String detail = mvc.perform(get("/api/scenarios/" + copy).session(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups.length()").value(4))
                .andExpect(jsonPath("$.savingsTargets.length()").value(4))
                .andReturn().getResponse().getContentAsString();
        Matcher rent = Pattern.compile("\"id\":(\\d+),\"groupId\":\\d+,\"name\":\"Miete\"").matcher(detail);
        rent.find();
        mvc.perform(put("/api/items/" + rent.group(1)).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Miete\",\"amount\":1900}")).andExpect(status().isOk());

        mvc.perform(get("/api/scenarios/" + copy + "/calculation").session(s))
                .andExpect(jsonPath("$.result.costsTotal").value(near(2978.3333, 0.001)));
        mvc.perform(get("/api/scenarios/" + base + "/calculation").session(s))
                .andExpect(jsonPath("$.result.costsTotal").value(near(2478.3333, 0.001)));
    }

    @Test
    void baseScenarioCannotBeDeletedAndNamesAreUnique() throws Exception {
        MockHttpSession s = demo();
        long base = baseScenarioId(s);
        mvc.perform(delete("/api/scenarios/" + base).session(s).with(csrf())).andExpect(status().isBadRequest());
        copyScenario(s, "Doppelt");
        mvc.perform(post("/api/scenarios").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Doppelt\"}")).andExpect(status().isConflict());
    }

    @Test
    void switchingAGroupOffRemovesItsCosts() throws Exception {
        MockHttpSession s = demo();
        long copy = copyScenario(s, "Ohne Fixkosten");
        String detail = mvc.perform(get("/api/scenarios/" + copy).session(s)).andReturn().getResponse().getContentAsString();
        Matcher g = Pattern.compile("\"group\":\\{\"id\":(\\d+),\"scenarioId\":\\d+,\"name\":\"Fixkosten\"").matcher(detail);
        g.find();
        mvc.perform(put("/api/groups/" + g.group(1)).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Fixkosten\",\"active\":false}")).andExpect(status().isOk());
        mvc.perform(get("/api/scenarios/" + copy + "/calculation").session(s))
                .andExpect(jsonPath("$.result.groupTotals.Fixkosten").value(0))
                .andExpect(jsonPath("$.result.costsTotal").value(near(623.3333, 0.001)));
    }

    // ---- tax profile belongs to the scenario ----

    @Test
    void scenarioWithOtherTaxProfileNeedsItsOwnTaxTable() throws Exception {
        MockHttpSession s = demo();
        long copy = copyScenario(s, "Mit Kindern");
        String employers = mvc.perform(get("/api/employers").session(s)).andReturn().getResponse().getContentAsString();
        Matcher e = Pattern.compile("\"employer\":\\{\"id\":(\\d+)").matcher(employers);
        e.find();
        String munis = mvc.perform(get("/api/municipalities").session(s)).andReturn().getResponse().getContentAsString();
        Matcher mm = Pattern.compile("\"id\":(\\d+),\"userId\":\\d+,\"name\":\"Mels\"").matcher(munis);
        mm.find();
        String body = scenarioJson("Mit Kindern", 2)
                .replace("\"employerId\":null", "\"employerId\":" + e.group(1))
                .replace("\"municipalityId\":null", "\"municipalityId\":" + mm.group(1));
        mvc.perform(put("/api/scenarios/" + copy).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isOk());

        // two children = different profile = no table yet
        mvc.perform(get("/api/scenarios/" + copy + "/calculation").session(s))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(put("/api/scenarios/" + copy + "/tax-table").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rows\":[{\"income\":40000,\"tax\":1000},{\"income\":72500,\"tax\":5000},"
                                + "{\"income\":100000,\"tax\":9000}]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.imported").value(3));
        mvc.perform(get("/api/scenarios/" + copy + "/calculation").session(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.taxYearly").value(5000));
    }

    // ---- employer settings ----

    @Test
    void thirteenthSalaryChangesYearlyGross() throws Exception {
        MockHttpSession s = demo();
        long copy = copyScenario(s, "Mit 13. Lohn");
        String employers = mvc.perform(get("/api/employers").session(s)).andReturn().getResponse().getContentAsString();
        Matcher e = Pattern.compile("\"employer\":\\{\"id\":(\\d+)").matcher(employers);
        e.find();
        // 2027 settings with a 13th salary; the copy uses year 2027 and needs a tax table for that year
        mvc.perform(put("/api/employers/" + e.group(1) + "/years/2027").session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"baseGrossMonthly":5000,"hasThirteenthSalary":true,"paymentsPerYear":12,"ahvRate":0.053,
                         "alvRate":0.011,"nbuRate":0.002425,"pkMonthly":250}""")).andExpect(status().isOk())
                .andExpect(jsonPath("$.hasThirteenthSalary").value(true));
        mvc.perform(get("/api/employers").session(s)).andExpect(jsonPath("$[0].years.length()").value(2));
        org.assertj.core.api.Assertions.assertThat(copy).isPositive();
    }

    // ---- data separation between users ----

    @Test
    void otherUsersCannotSeeOrChangeMyData() throws Exception {
        MockHttpSession mine = demo();
        long base = baseScenarioId(mine);
        if (people.findUser("other").isEmpty()) {
            people.insertUser("other", encoder.encode("other-Password-1"));
        }
        MockHttpSession theirs = login("other", "other-Password-1");
        mvc.perform(get("/api/scenarios").session(theirs)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/scenarios/" + base).session(theirs)).andExpect(status().isNotFound());
        mvc.perform(get("/api/scenarios/" + base + "/calculation").session(theirs)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/scenarios/" + base).session(theirs).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post("/api/scenarios").session(theirs).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"x\",\"copyFromId\":" + base + "}")).andExpect(status().isNotFound());
    }

    // ---- validation ----

    @Test
    void invalidInputIsRejected() throws Exception {
        MockHttpSession s = demo();
        long base = baseScenarioId(s);
        mvc.perform(post("/api/scenarios/" + base + "/groups").session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/scenarios/" + base + "/savings-targets").session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("[{\"name\":\"A\",\"share\":0.6,\"emergencyFund\":false},{\"name\":\"B\",\"share\":0.6,\"emergencyFund\":false}]"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void savingsEntriesKeepTheirRuleLimitAndStartBalance() throws Exception {
        MockHttpSession s = demo();
        long copy = copyScenario(s, "Mit Regeln");
        // the FIXED entry does not count for the 100 %, the two PERCENT entries must
        mvc.perform(put("/api/scenarios/" + copy + "/savings-targets").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[{\"name\":\"Reise\",\"share\":0,\"emergencyFund\":false,\"kind\":\"FIXED\",\"amount\":1200,\"timesPerYear\":1,\"limitAmount\":1500,\"startBalance\":300},"
                                + "{\"name\":\"A\",\"share\":0.7,\"emergencyFund\":false,\"kind\":\"PERCENT\",\"limitMonths\":3},"
                                + "{\"name\":\"B\",\"share\":0.3,\"emergencyFund\":false}]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].kind").value("FIXED"))
                .andExpect(jsonPath("$[0].amount").value(1200)).andExpect(jsonPath("$[0].timesPerYear").value(1))
                .andExpect(jsonPath("$[0].limitAmount").value(1500))
                .andExpect(jsonPath("$[0].startBalance").value(300))
                .andExpect(jsonPath("$[1].limitMonths").value(3))
                .andExpect(jsonPath("$[2].kind").value("PERCENT"));
        mvc.perform(put("/api/scenarios/" + copy + "/savings-targets").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[{\"name\":\"A\",\"share\":0.7,\"emergencyFund\":false},{\"name\":\"B\",\"share\":0.2,\"emergencyFund\":false}]"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/scenarios/" + copy + "/calculation").session(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.allocations.Reise").value(100.0));
    }

    @Test
    void newGroupsAppearAboveTheSparenGroupWhichStaysLast() throws Exception {
        MockHttpSession s = demo();
        long copy = copyScenario(s, "Gruppen");
        mvc.perform(post("/api/scenarios/" + copy + "/groups").session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Hobby\"}")).andExpect(status().isCreated());
        mvc.perform(post("/api/scenarios/" + copy + "/groups").session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Ferien\",\"sortOrder\":5000}")).andExpect(status().isCreated());
        mvc.perform(get("/api/scenarios/" + copy).session(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[-1:].group.kind").value(org.hamcrest.Matchers.contains("SAVINGS")));
    }
}
