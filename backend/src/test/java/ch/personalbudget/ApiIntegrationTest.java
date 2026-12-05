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
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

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

    private long copyScenarioFrom(MockHttpSession s, long source, String name) throws Exception {
        String body = mvc.perform(post("/api/scenarios").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"%s\",\"copyFromId\":%d}".formatted(name, source)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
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


    /** A complete employer request body (start salary, pay model and the first deductions). */
    private static String employerBody(String name) {
        return """
                {"name":"%s","startDate":"2026-01-01","baseGrossMonthly":5000,"hasThirteenthSalary":false,
                 "paymentsPerYear":12,"thirteenthMonths":[],
                 "deduction":{"ahvRate":0.053,"alvRate":0.011,"nbuRate":0.002425,"pkMonthly":250}}""".formatted(name);
    }

    @Test
    void withoutATaxTableEverythingThatDoesNotNeedTheTaxIsStillCalculated() throws Exception {
        MockHttpSession s = demo();
        long id = copyScenario(s, "Ohne Steuertabelle");
        try {
            // no municipality: the full calculation refuses, the partial one leaves the tax-dependent figures empty
            String base = mvc.perform(get("/api/scenarios/" + baseScenarioId(s)).session(s)).andReturn()
                    .getResponse().getContentAsString();
            Matcher employer = Pattern.compile("\"employerId\":(\\d+)").matcher(base);
            employer.find();
            mvc.perform(put("/api/scenarios/" + id).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(scenarioJson("Ohne Steuertabelle", 0)
                            .replace("\"employerId\":null", "\"employerId\":" + employer.group(1))))
                    .andExpect(status().isOk());
            mvc.perform(get("/api/scenarios/" + id + "/calculation").session(s))
                    .andExpect(status().isUnprocessableEntity());
            mvc.perform(get("/api/scenarios/" + id + "/calculation/without-tax").session(s))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.net").isNumber())
                    .andExpect(jsonPath("$.result.groupTotals.Fixkosten").isNumber())
                    .andExpect(jsonPath("$.result.primaryAmounts").isNotEmpty())
                    .andExpect(jsonPath("$.result.taxMonthly").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.result.disposable").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.result.surplus").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.result.surplusPercent").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.result.allocations").isEmpty())
                    .andExpect(jsonPath("$.warnings").isEmpty());
        } finally {
            mvc.perform(delete("/api/scenarios/" + id).session(s).with(csrf()));
        }
    }

    @Test
    void scenariosAreListedWithTheBaseFirstThenAToZ() throws Exception {
        MockHttpSession s = demo();
        java.util.List<Long> ids = new java.util.ArrayList<>();
        try {
            for (String name : new String[]{"zz Umzug", "Zz Ferien", "ÄÄ Auto", "AB Velo"}) {
                ids.add(copyScenario(s, name));
            }
            String body = mvc.perform(get("/api/scenarios").session(s)).andReturn().getResponse()
                    .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("\"name\":\"([^\"]*)\"").matcher(body);
            java.util.List<String> names = new java.util.ArrayList<>();
            while (m.find()) {
                names.add(m.group(1));
            }
            org.assertj.core.api.Assertions.assertThat(names).first().isEqualTo("Monatsbudget");
            org.assertj.core.api.Assertions.assertThat(names)
                    .containsSubsequence("ÄÄ Auto", "AB Velo", "Zz Ferien", "zz Umzug");
        } finally {
            for (long id : ids) {
                mvc.perform(delete("/api/scenarios/" + id).session(s).with(csrf()));
            }
        }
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
                .content(employerBody("Test AG"))).andExpect(status().isCreated());
        MvcResult again = mvc.perform(post("/api/auth/demo-login").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"empty\":true}")).andExpect(status().isOk()).andReturn();
        mvc.perform(get("/api/employers").session((MockHttpSession) again.getRequest().getSession(false)))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void anEmployerNameCanBeUsedOnlyOnce() throws Exception {
        MockHttpSession s = demo();
        mvc.perform(post("/api/employers").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(employerBody("Zweite AG"))).andExpect(status().isCreated());
        mvc.perform(post("/api/employers").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(employerBody(" zweite ag "))).andExpect(status().isConflict());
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
                .andExpect(jsonPath("$.result.emergencyTarget").value(near(13730.04, 0.001)))
                .andExpect(jsonPath("$.warnings").isEmpty());
    }

    // ---- scenarios ----

    @Test
    void aNewScenarioCanBeCreatedWithItsOwnSettings() throws Exception {
        MockHttpSession s = demo();
        String settings = """
                {"name":"ignored","year":2027,"taxCivilStatus":"VERHEIRATET","taxDenomination":"KONFESSIONSLOS",
                 "taxChildren":2,"safetyMargin":0.05,"homeofficeDays":3,"holidayWeeks":6,"savingsThreshold":0.1,
                 "pillar3aYearly":0,"emergencyMonths":3,"emergencyBalance":0%s}""";
        String body = "{\"name\":\"Neu mit Werten\",\"settings\":" + settings.formatted("") + "}";
        String created = mvc.perform(post("/api/scenarios").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Matcher m = Pattern.compile("\"id\":(\\d+)").matcher(created);
        m.find();
        mvc.perform(get("/api/scenarios/" + m.group(1)).session(s))
                .andExpect(jsonPath("$.scenario.name").value("Neu mit Werten"))
                .andExpect(jsonPath("$.scenario.year").value(2027))
                .andExpect(jsonPath("$.scenario.taxChildren").value(2))
                .andExpect(jsonPath("$.groups.length()").value(4));

        // a refused request leaves no scenario behind
        String unknown = "{\"name\":\"Kaputt\",\"settings\":" + settings.formatted(",\"employerId\":999999") + "}";
        mvc.perform(post("/api/scenarios").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(unknown)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/scenarios").session(s))
                .andExpect(jsonPath("$[?(@.name == 'Kaputt')]").isEmpty());
    }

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
                .andExpect(jsonPath("$.result.costsTotal").value(near(2978.34, 0.001)));
        mvc.perform(get("/api/scenarios/" + base + "/calculation").session(s))
                .andExpect(jsonPath("$.result.costsTotal").value(near(2478.34, 0.001)));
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
                .andExpect(jsonPath("$.result.costsTotal").value(near(623.34, 0.001)));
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
    void anEmployerIsUpdatedWithItsPayModel() throws Exception {
        MockHttpSession s = demo();
        String created = mvc.perform(post("/api/employers").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(employerBody("Modell AG")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.employer.startDate").value("2026-01-01"))
                .andExpect(jsonPath("$.employer.thirteenthMonths.length()").value(0))
                .andExpect(jsonPath("$.deductions.length()").value(1))
                .andExpect(jsonPath("$.deductions[0].validFrom").value("2026-01-01"))
                .andReturn().getResponse().getContentAsString();
        int id = com.jayway.jsonpath.JsonPath.read(created, "$.employer.id");

        // 13th salary paid out in June and December (given in the wrong order and twice)
        mvc.perform(put("/api/employers/" + id).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Modell AG","startDate":"2026-01-01","endDate":"2027-06-30",
                                 "baseGrossMonthly":5200,"hasThirteenthSalary":true,"paymentsPerYear":13,
                                 "thirteenthMonths":[12,6,6]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employer.hasThirteenthSalary").value(true))
                .andExpect(jsonPath("$.employer.paymentsPerYear").value(13))
                .andExpect(jsonPath("$.employer.endDate").value("2027-06-30"))
                .andExpect(jsonPath("$.employer.thirteenthMonths[0]").value(6))
                .andExpect(jsonPath("$.employer.thirteenthMonths[1]").value(12))
                .andExpect(jsonPath("$.employer.thirteenthMonths.length()").value(2));

        // without a 13th salary no months are kept
        mvc.perform(put("/api/employers/" + id).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Modell AG","startDate":"2026-01-01","baseGrossMonthly":5200,
                                 "hasThirteenthSalary":false,"paymentsPerYear":12,"thirteenthMonths":[6]}"""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.employer.thirteenthMonths.length()").value(0));
    }

    @Test
    void theMonthlyBonusIsSavedWithTheEmployerAsDatedVersions() throws Exception {
        MockHttpSession s = demo();
        String withBonus = employerBody("Bonus AG").replaceFirst("\\{",
                "{\"hasMonthlyBonus\":true,\"bonuses\":[{\"amount\":80.60}],");
        String created = mvc.perform(post("/api/employers").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(withBonus))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.employer.hasMonthlyBonus").value(true))
                .andExpect(jsonPath("$.bonuses.length()").value(1))
                .andExpect(jsonPath("$.bonuses[0].validFrom").value("2026-01-01"))
                .andExpect(jsonPath("$.bonuses[0].amount").value(80.6))
                .andReturn().getResponse().getContentAsString();
        int id = com.jayway.jsonpath.JsonPath.read(created, "$.employer.id");

        // the budget of a scenario with this employer counts the bonus
        long scenario = copyScenario(s, "Mit Bonus");
        try {
            mvc.perform(put("/api/scenarios/" + scenario).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(scenarioJson("Mit Bonus", 0).replace("\"employerId\":null", "\"employerId\":" + id)))
                    .andExpect(status().isOk());
            mvc.perform(get("/api/scenarios/" + scenario + "/calculation/without-tax").session(s))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.grossMonthly").value(5080.6))
                    .andExpect(jsonPath("$.result.grossYearly").value(60967.2));
        } finally {
            mvc.perform(delete("/api/scenarios/" + scenario).session(s).with(csrf()));
        }

        String update = """
                {"name":"Bonus AG","startDate":"2026-01-01","baseGrossMonthly":5000,"hasThirteenthSalary":false,
                 "paymentsPerYear":12,"hasMonthlyBonus":%s,"bonuses":[%s]}""";
        // the same date replaces the version, another date adds one (newest first)
        mvc.perform(put("/api/employers/" + id).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted(true, """
                                {"validFrom":"2026-01-01","amount":85},{"validFrom":"2027-01-01","amount":0}""")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bonuses.length()").value(2))
                .andExpect(jsonPath("$.bonuses[0].validFrom").value("2027-01-01"))
                .andExpect(jsonPath("$.bonuses[1].amount").value(85.0));
        // switching it off keeps the versions
        mvc.perform(put("/api/employers/" + id).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted(false, "")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employer.hasMonthlyBonus").value(false))
                .andExpect(jsonPath("$.bonuses.length()").value(2));
        // a negative amount and a change without a date are refused, and nothing of the request is saved
        mvc.perform(put("/api/employers/" + id).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted(true, "{\"validFrom\":\"2026-05-01\",\"amount\":-1}")))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/employers/" + id).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted(true, "{\"amount\":10}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("BONUS_DATE_REQUIRED"));
        mvc.perform(get("/api/employers").session(s))
                .andExpect(jsonPath("$[?(@.employer.name=='Bonus AG')].employer.hasMonthlyBonus").value(false))
                .andExpect(jsonPath("$[?(@.employer.name=='Bonus AG')].bonuses.length()").value(2));
    }

    @Test
    void anEmployerNeedsValidDatesAndDeductions() throws Exception {
        MockHttpSession s = demo();
        mvc.perform(post("/api/employers").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Ohne Abzüge","startDate":"2026-01-01","baseGrossMonthly":5000,
                                 "hasThirteenthSalary":false,"paymentsPerYear":12}"""))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("DEDUCTION_REQUIRED"));
        mvc.perform(post("/api/employers").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(employerBody("Rückwärts AG").replace("\"startDate\":\"2026-01-01\"",
                                "\"startDate\":\"2026-01-01\",\"endDate\":\"2025-12-31\"")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("INVALID_PERIOD"));
    }

    @Test
    void deductionsAreDatedVersions() throws Exception {
        MockHttpSession s = demo();
        String created = mvc.perform(post("/api/employers").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(employerBody("Versions AG")))
                .andReturn().getResponse().getContentAsString();
        int id = com.jayway.jsonpath.JsonPath.read(created, "$.employer.id");
        int first = com.jayway.jsonpath.JsonPath.read(created, "$.deductions[0].id");

        // the last version cannot be deleted
        mvc.perform(delete("/api/employers/" + id + "/deductions/" + first).session(s).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("LAST_DEDUCTION"));

        String json = "{\"validFrom\":\"2026-03-14\",\"ahvRate\":0.053,\"alvRate\":0.011,"
                + "\"nbuRate\":0.002425,\"pkMonthly\":%s}";
        mvc.perform(post("/api/employers/" + id + "/deductions").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.formatted(300)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deductions.length()").value(2))
                .andExpect(jsonPath("$.deductions[0].validFrom").value("2026-03-14")); // newest first
        // the same date again replaces the version
        mvc.perform(post("/api/employers/" + id + "/deductions").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.formatted(310)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deductions.length()").value(2))
                .andExpect(jsonPath("$.deductions[0].pkMonthly").value(310));
        mvc.perform(delete("/api/employers/" + id + "/deductions/" + first).session(s).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deductions.length()").value(1));
    }

    @Test
    void aRaiseChangesTheSalaryOfTheBudget() throws Exception {
        MockHttpSession s = demo();
        long base = baseScenarioId(s);
        double before = ((Number) com.jayway.jsonpath.JsonPath.read(mvc.perform(get("/api/scenarios/" + base
                + "/calculation").session(s)).andReturn().getResponse().getContentAsString(),
                "$.result.grossMonthly")).doubleValue();
        org.assertj.core.api.Assertions.assertThat(before).isEqualTo(6000.0);

        String employers = mvc.perform(get("/api/employers").session(s)).andReturn().getResponse().getContentAsString();
        java.util.List<Number> found = com.jayway.jsonpath.JsonPath.read(employers, "$[?(@.employer.name=='Demo AG')].employer.id");
        long employer = found.get(0).longValue();
        String raise = mvc.perform(post("/api/salary-changes").session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employerId\":%d,\"effectiveOn\":\"2026-01-02\",\"grossMonthly\":6500}"
                        .formatted(employer))).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();
        int raiseId = com.jayway.jsonpath.JsonPath.read(raise, "$.id");
        try {
            mvc.perform(get("/api/scenarios/" + base + "/calculation").session(s))
                    .andExpect(jsonPath("$.result.grossMonthly").value(6500));
        } finally {
            // the demo data is shared with the other tests of this class
            mvc.perform(delete("/api/salary-changes/" + raiseId).session(s).with(csrf()))
                    .andExpect(status().isNoContent());
        }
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
    void theRoundingSinkIsSavedCopiedAndUsedByTheSplit() throws Exception {
        MockHttpSession s = demo();
        long copy = copyScenario(s, "Mit Rest");
        long second = 0;
        try {
            String a = "{\"name\":\"A\",\"share\":0.3333,\"emergencyFund\":false}";
            String b = "{\"name\":\"B\",\"share\":0.3333,\"emergencyFund\":false,\"roundingSink\":true}";
            String c = "{\"name\":\"C\",\"share\":0.3334,\"emergencyFund\":false,\"roundingSink\":false}";
            putTargets(s, copy, "[" + a + "," + b + "," + c + "]").andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].roundingSink").value(false))
                    .andExpect(jsonPath("$[1].roundingSink").value(true))
                    .andExpect(jsonPath("$[2].roundingSink").value(false));

            // the amounts are in whole Rappen and add up to what is split
            String body = mvc.perform(get("/api/scenarios/" + copy + "/calculation").session(s))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            java.math.BigDecimal rest = number(body, "$.result.remainingToSplit");
            java.math.BigDecimal sum = java.math.BigDecimal.ZERO;
            for (String name : new String[]{"A", "B", "C"}) {
                java.math.BigDecimal amount = number(body, "$.result.allocations." + name);
                org.assertj.core.api.Assertions.assertThat(amount.stripTrailingZeros().scale()).isLessThanOrEqualTo(2);
                sum = sum.add(amount);
            }
            org.assertj.core.api.Assertions.assertThat(sum).isEqualByComparingTo(rest);

            second = copyScenarioFrom(s, copy, "Kopie mit Rest");
            mvc.perform(get("/api/scenarios/" + second).session(s)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.savingsTargets[1].roundingSink").value(true));

            // refused: two sinks, a limit (CHF or months), the emergency fund, a position that is not a percentage
            String all = "\"share\":1,\"emergencyFund\":false,\"roundingSink\":true";
            for (String bad : new String[]{
                    "[" + b + "," + b.replace("\"B\"", "\"D\"") + "," + c + "]",
                    "[{\"name\":\"A\"," + all + ",\"limitAmount\":100}]",
                    "[{\"name\":\"A\"," + all + ",\"limitMonths\":3}]",
                    "[{\"name\":\"A\"," + all.replace("\"emergencyFund\":false", "\"emergencyFund\":true") + "}]",
                    "[{\"name\":\"A\",\"share\":0,\"emergencyFund\":false,\"kind\":\"FIXED\",\"amount\":5,\"roundingSink\":true}]",
                    "[{\"name\":\"A\",\"share\":0,\"emergencyFund\":false,\"kind\":\"PRIMARY\",\"amount\":5,\"roundingSink\":true}]"}) {
                putTargets(s, copy, bad).andExpect(status().isBadRequest());
            }
            mvc.perform(get("/api/scenarios/" + copy).session(s))
                    .andExpect(jsonPath("$.savingsTargets.length()").value(3)); // nothing was replaced
        } finally {
            mvc.perform(delete("/api/scenarios/" + copy).session(s).with(csrf()));
            if (second != 0) {
                mvc.perform(delete("/api/scenarios/" + second).session(s).with(csrf()));
            }
        }
    }

    private org.springframework.test.web.servlet.ResultActions putTargets(MockHttpSession s, long scenario,
                                                                          String json) throws Exception {
        return mvc.perform(put("/api/scenarios/" + scenario + "/savings-targets").session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static java.math.BigDecimal number(String json, String path) {
        Object value = com.jayway.jsonpath.JsonPath.read(json, path);
        return new java.math.BigDecimal(value.toString());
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
