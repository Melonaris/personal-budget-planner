package ch.personalbudget;

import jakarta.servlet.http.Cookie;
import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.security.AuthService;
import ch.personalbudget.security.SessionCookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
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
    ch.personalbudget.data.ScenarioRepo scenarios;
    @Autowired
    ch.personalbudget.tax.TaxProfileService profiles;
    @Autowired
    AuthService auth;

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

    private Cookie demo() throws Exception {
        return TestLogin.demo(mvc);
    }

    private long baseScenarioId(Cookie s) throws Exception {
        String body = mvc.perform(get("/api/scenarios").cookie(s)).andReturn().getResponse().getContentAsString();
        Matcher m = Pattern.compile("\"id\":(\\d+),\"isBase\":true").matcher(body);
        if (!m.find()) {
            throw new AssertionError("no base scenario in " + body);
        }
        return Long.parseLong(m.group(1));
    }

    private long copyScenario(Cookie s, String name) throws Exception {
        String body = mvc.perform(post("/api/scenarios").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"%s\"}".formatted(name))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Matcher m = Pattern.compile("\"id\":(\\d+)").matcher(body);
        m.find();
        return Long.parseLong(m.group(1));
    }

    private long copyScenarioFrom(Cookie s, long source, String name) throws Exception {
        String body = mvc.perform(post("/api/scenarios").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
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
        Cookie s = demo();
        long id = copyScenario(s, "Ohne Steuertabelle");
        try {
            // no municipality: the full calculation refuses, the partial one leaves the tax-dependent figures empty
            String base = mvc.perform(get("/api/scenarios/" + baseScenarioId(s)).cookie(s)).andReturn()
                    .getResponse().getContentAsString();
            Matcher employer = Pattern.compile("\"employerId\":(\\d+)").matcher(base);
            employer.find();
            mvc.perform(put("/api/scenarios/" + id).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(scenarioJson("Ohne Steuertabelle", 0)
                            .replace("\"employerId\":null", "\"employerId\":" + employer.group(1))))
                    .andExpect(status().isOk());
            mvc.perform(get("/api/scenarios/" + id + "/calculation").cookie(s))
                    .andExpect(status().isUnprocessableEntity());
            mvc.perform(get("/api/scenarios/" + id + "/calculation/without-tax").cookie(s))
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
            mvc.perform(delete("/api/scenarios/" + id).cookie(s).with(csrf()));
        }
    }

    @Test
    void scenariosAreListedWithTheBaseFirstThenAToZ() throws Exception {
        Cookie s = demo();
        java.util.List<Long> ids = new java.util.ArrayList<>();
        try {
            for (String name : new String[]{"zz Umzug", "Zz Ferien", "ÄÄ Auto", "AB Velo"}) {
                ids.add(copyScenario(s, name));
            }
            String body = mvc.perform(get("/api/scenarios").cookie(s)).andReturn().getResponse()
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
                mvc.perform(delete("/api/scenarios/" + id).cookie(s).with(csrf()));
            }
        }
    }

    // ---- login and protection ----

    @Test
    void demoModeOffersALoginWithoutCredentials() throws Exception {
        mvc.perform(get("/api/auth/mode")).andExpect(status().isOk()).andExpect(jsonPath("$.demo").value(true));
        Cookie s = demoLogin("{\"empty\":false}");
        mvc.perform(get("/api/scenarios").cookie(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(org.hamcrest.Matchers.greaterThan(0)));

        // the empty demo has a budget without any group except Sparen
        Cookie empty = demoLogin("{\"empty\":true}");
        mvc.perform(get("/api/employers").cookie(empty)).andExpect(jsonPath("$.length()").value(0));
        // whatever was entered there is gone at the next empty demo login
        mvc.perform(post("/api/employers").cookie(empty).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(employerBody("Test AG"))).andExpect(status().isCreated());
        Cookie again = demoLogin("{\"empty\":true}");
        mvc.perform(get("/api/employers").cookie(again)).andExpect(jsonPath("$.length()").value(0));

        // the filled demo comes back after the empty one, and then keeps what is entered in it
        Cookie filled = demoLogin("{\"empty\":false}");
        mvc.perform(get("/api/employers").cookie(filled)).andExpect(jsonPath("$[0].employer.name").value("Demo AG"));
        mvc.perform(post("/api/accounts").cookie(filled).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Bleibt\"}")).andExpect(status().isCreated());
        Cookie later = demoLogin("{\"empty\":false}");
        mvc.perform(get("/api/accounts").cookie(later)).andExpect(jsonPath("$[?(@.name == 'Bleibt')]").isNotEmpty());
        demoLogin("{\"empty\":true}");
        Cookie fresh = demoLogin("{\"empty\":false}");
        mvc.perform(get("/api/accounts").cookie(fresh)).andExpect(jsonPath("$[?(@.name == 'Bleibt')]").isEmpty());
    }

    private Cookie demoLogin(String body) throws Exception {
        return mvc.perform(post("/api/auth/demo-login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SessionCookie.NAME);
    }

    @Test
    void anEmployerNameCanBeUsedOnlyOnce() throws Exception {
        Cookie s = demo();
        mvc.perform(post("/api/employers").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(employerBody("Zweite AG"))).andExpect(status().isCreated());
        mvc.perform(post("/api/employers").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(employerBody(" zweite ag "))).andExpect(status().isConflict());
    }

    @Test
    void apiRequiresLogin() throws Exception {
        mvc.perform(get("/api/scenarios")).andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPasswordIsRejectedAndRightPasswordWorks() throws Exception {
        mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"wrong\"}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/session").cookie(demo())).andExpect(status().isNoContent());
    }

    @Test
    void changingRequestsNeedACsrfToken() throws Exception {
        Cookie s = demo();
        mvc.perform(post("/api/scenarios").cookie(s).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"x\"}")).andExpect(status().isForbidden());
    }

    // ---- calculation through the API ----

    @Test
    void baseScenarioCalculationMatchesTheEngineTestsForTheSameDemoNumbers() throws Exception {
        Cookie s = demo();
        long id = baseScenarioId(s);
        mvc.perform(get("/api/scenarios/" + id + "/calculation").cookie(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.net").value(5351.45))
                .andExpect(jsonPath("$.result.taxYearly").value(7020))
                .andExpect(jsonPath("$.result.surplusPercent").value(48))
                .andExpect(jsonPath("$.result.emergencyTarget").value(near(13730.04, 0.001)))
                .andExpect(jsonPath("$.warnings").isEmpty());
    }

    // ---- scenarios ----

    @Test
    void aNewScenarioCanBeCreatedWithItsOwnSettings() throws Exception {
        Cookie s = demo();
        String settings = """
                {"name":"ignored","year":2027,"taxCivilStatus":"VERHEIRATET","taxDenomination":"KONFESSIONSLOS",
                 "taxChildren":2,"safetyMargin":0.05,"homeofficeDays":3,"holidayWeeks":6,"savingsThreshold":0.1,
                 "pillar3aYearly":0,"emergencyMonths":3,"emergencyBalance":0%s}""";
        String body = "{\"name\":\"Neu mit Werten\",\"settings\":" + settings.formatted("") + "}";
        String created = mvc.perform(post("/api/scenarios").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Matcher m = Pattern.compile("\"id\":(\\d+)").matcher(created);
        m.find();
        mvc.perform(get("/api/scenarios/" + m.group(1)).cookie(s))
                .andExpect(jsonPath("$.scenario.name").value("Neu mit Werten"))
                .andExpect(jsonPath("$.scenario.year").value(2027))
                .andExpect(jsonPath("$.scenario.taxChildren").value(2))
                .andExpect(jsonPath("$.groups.length()").value(4));

        // a refused request leaves no scenario behind
        String unknown = "{\"name\":\"Kaputt\",\"settings\":" + settings.formatted(",\"employerId\":999999") + "}";
        mvc.perform(post("/api/scenarios").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(unknown)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/scenarios").cookie(s))
                .andExpect(jsonPath("$[?(@.name == 'Kaputt')]").isEmpty());
    }

    @Test
    void copiedScenarioChangesIndependentlyFromTheBase() throws Exception {
        Cookie s = demo();
        long base = baseScenarioId(s);
        long copy = copyScenario(s, "Mit Umzug");
        String detail = mvc.perform(get("/api/scenarios/" + copy).cookie(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups.length()").value(4))
                .andExpect(jsonPath("$.savingsTargets.length()").value(4))
                .andReturn().getResponse().getContentAsString();
        Matcher rent = Pattern.compile("\"id\":(\\d+),\"groupId\":\\d+,\"name\":\"Miete\"").matcher(detail);
        rent.find();
        mvc.perform(put("/api/items/" + rent.group(1)).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Miete\",\"amount\":1900}")).andExpect(status().isOk());

        mvc.perform(get("/api/scenarios/" + copy + "/calculation").cookie(s))
                .andExpect(jsonPath("$.result.costsTotal").value(near(2978.34, 0.001)));
        mvc.perform(get("/api/scenarios/" + base + "/calculation").cookie(s))
                .andExpect(jsonPath("$.result.costsTotal").value(near(2478.34, 0.001)));
    }

    @Test
    void baseScenarioCannotBeDeletedAndNamesAreUnique() throws Exception {
        Cookie s = demo();
        long base = baseScenarioId(s);
        mvc.perform(delete("/api/scenarios/" + base).cookie(s).with(csrf())).andExpect(status().isBadRequest());
        copyScenario(s, "Doppelt");
        mvc.perform(post("/api/scenarios").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Doppelt\"}")).andExpect(status().isConflict());
    }

    @Test
    void switchingAGroupOffRemovesItsCosts() throws Exception {
        Cookie s = demo();
        long copy = copyScenario(s, "Ohne Fixkosten");
        String detail = mvc.perform(get("/api/scenarios/" + copy).cookie(s)).andReturn().getResponse().getContentAsString();
        Matcher g = Pattern.compile("\"group\":\\{\"id\":(\\d+),\"scenarioId\":\\d+,\"name\":\"Fixkosten\"").matcher(detail);
        g.find();
        mvc.perform(put("/api/groups/" + g.group(1)).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Fixkosten\",\"active\":false}")).andExpect(status().isOk());
        mvc.perform(get("/api/scenarios/" + copy + "/calculation").cookie(s))
                .andExpect(jsonPath("$.result.groupTotals.Fixkosten").value(0))
                .andExpect(jsonPath("$.result.costsTotal").value(near(623.34, 0.001)));
    }

    // ---- tax profile belongs to the scenario ----

    @Test
    void scenarioWithOtherTaxProfileNeedsItsOwnTaxTable() throws Exception {
        Cookie s = demo();
        long copy = copyScenario(s, "Mit Kindern");
        String employers = mvc.perform(get("/api/employers").cookie(s)).andReturn().getResponse().getContentAsString();
        Matcher e = Pattern.compile("\"employer\":\\{\"id\":(\\d+)").matcher(employers);
        e.find();
        String munis = mvc.perform(get("/api/municipalities").cookie(s)).andReturn().getResponse().getContentAsString();
        Matcher mm = Pattern.compile("\"id\":(\\d+),\"name\":\"Mels\"").matcher(munis);
        mm.find();
        String body = scenarioJson("Mit Kindern", 2)
                .replace("\"employerId\":null", "\"employerId\":" + e.group(1))
                .replace("\"municipalityId\":null", "\"municipalityId\":" + mm.group(1));
        mvc.perform(put("/api/scenarios/" + copy).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isOk());

        // two children = different profile = no table yet
        mvc.perform(get("/api/scenarios/" + copy + "/calculation").cookie(s))
                .andExpect(status().isUnprocessableEntity());

        // its own table (the app fetches it from the ESTV; here it is saved directly)
        var scenario = scenarios.find(copy).orElseThrow();
        var profile = profiles.profile(scenario);
        people.replaceTaxTable(scenario.municipalityId(), scenario.year(), profile.hash(), profile.householdHash(),
                "TEST", java.util.List.of(new ch.personalbudget.data.Rows.TaxRowEntry(java.math.BigDecimal.valueOf(40000), java.math.BigDecimal.valueOf(1000)),
                        new ch.personalbudget.data.Rows.TaxRowEntry(java.math.BigDecimal.valueOf(72500), java.math.BigDecimal.valueOf(5000)),
                        new ch.personalbudget.data.Rows.TaxRowEntry(java.math.BigDecimal.valueOf(100000), java.math.BigDecimal.valueOf(9000))));
        mvc.perform(get("/api/scenarios/" + copy + "/calculation").cookie(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.taxYearly").value(5000));
    }

    // ---- employer settings ----

    @Test
    void anEmployerIsUpdatedWithItsPayModel() throws Exception {
        Cookie s = demo();
        String created = mvc.perform(post("/api/employers").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(employerBody("Modell AG")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.employer.startDate").value("2026-01-01"))
                .andExpect(jsonPath("$.employer.thirteenthMonths.length()").value(0))
                .andExpect(jsonPath("$.deductions.length()").value(1))
                .andExpect(jsonPath("$.deductions[0].validFrom").value("2026-01-01"))
                .andReturn().getResponse().getContentAsString();
        int id = com.jayway.jsonpath.JsonPath.read(created, "$.employer.id");

        // 13th salary paid out in June and December (given in the wrong order and twice)
        mvc.perform(put("/api/employers/" + id).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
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
        mvc.perform(put("/api/employers/" + id).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Modell AG","startDate":"2026-01-01","baseGrossMonthly":5200,
                                 "hasThirteenthSalary":false,"paymentsPerYear":12,"thirteenthMonths":[6]}"""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.employer.thirteenthMonths.length()").value(0));
    }

    @Test
    void theMonthlyBonusIsSavedWithTheEmployerAsDatedVersions() throws Exception {
        Cookie s = demo();
        String withBonus = employerBody("Bonus AG").replaceFirst("\\{",
                "{\"hasMonthlyBonus\":true,\"bonuses\":[{\"amount\":80.60}],");
        String created = mvc.perform(post("/api/employers").cookie(s).with(csrf())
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
            mvc.perform(put("/api/scenarios/" + scenario).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(scenarioJson("Mit Bonus", 0).replace("\"employerId\":null", "\"employerId\":" + id)))
                    .andExpect(status().isOk());
            mvc.perform(get("/api/scenarios/" + scenario + "/calculation/without-tax").cookie(s))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.grossMonthly").value(5080.6))
                    .andExpect(jsonPath("$.result.grossYearly").value(60967.2));
        } finally {
            mvc.perform(delete("/api/scenarios/" + scenario).cookie(s).with(csrf()));
        }

        String update = """
                {"name":"Bonus AG","startDate":"2026-01-01","baseGrossMonthly":5000,"hasThirteenthSalary":false,
                 "paymentsPerYear":12,"hasMonthlyBonus":%s,"bonuses":[%s]}""";
        // the same date replaces the version, another date adds one (newest first)
        mvc.perform(put("/api/employers/" + id).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted(true, """
                                {"validFrom":"2026-01-01","amount":85},{"validFrom":"2027-01-01","amount":0}""")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bonuses.length()").value(2))
                .andExpect(jsonPath("$.bonuses[0].validFrom").value("2027-01-01"))
                .andExpect(jsonPath("$.bonuses[1].amount").value(85.0));
        // switching it off keeps the versions
        mvc.perform(put("/api/employers/" + id).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted(false, "")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employer.hasMonthlyBonus").value(false))
                .andExpect(jsonPath("$.bonuses.length()").value(2));
        // a negative amount and a change without a date are refused, and nothing of the request is saved
        mvc.perform(put("/api/employers/" + id).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted(true, "{\"validFrom\":\"2026-05-01\",\"amount\":-1}")))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/employers/" + id).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted(true, "{\"amount\":10}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("BONUS_DATE_REQUIRED"));
        mvc.perform(get("/api/employers").cookie(s))
                .andExpect(jsonPath("$[?(@.employer.name=='Bonus AG')].employer.hasMonthlyBonus").value(false))
                .andExpect(jsonPath("$[?(@.employer.name=='Bonus AG')].bonuses.length()").value(2));
    }

    @Test
    void anEmployerNeedsValidDatesAndDeductions() throws Exception {
        Cookie s = demo();
        mvc.perform(post("/api/employers").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Ohne Abzüge","startDate":"2026-01-01","baseGrossMonthly":5000,
                                 "hasThirteenthSalary":false,"paymentsPerYear":12}"""))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("DEDUCTION_REQUIRED"));
        mvc.perform(post("/api/employers").cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(employerBody("Rückwärts AG").replace("\"startDate\":\"2026-01-01\"",
                                "\"startDate\":\"2026-01-01\",\"endDate\":\"2025-12-31\"")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("INVALID_PERIOD"));
    }

    @Test
    void deductionsAreDatedVersions() throws Exception {
        Cookie s = demo();
        String created = mvc.perform(post("/api/employers").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(employerBody("Versions AG")))
                .andReturn().getResponse().getContentAsString();
        int id = com.jayway.jsonpath.JsonPath.read(created, "$.employer.id");
        int first = com.jayway.jsonpath.JsonPath.read(created, "$.deductions[0].id");

        // the last version cannot be deleted
        mvc.perform(delete("/api/employers/" + id + "/deductions/" + first).cookie(s).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("LAST_DEDUCTION"));

        String json = "{\"validFrom\":\"2026-03-14\",\"ahvRate\":0.053,\"alvRate\":0.011,"
                + "\"nbuRate\":0.002425,\"pkMonthly\":%s}";
        mvc.perform(post("/api/employers/" + id + "/deductions").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.formatted(300)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deductions.length()").value(2))
                .andExpect(jsonPath("$.deductions[0].validFrom").value("2026-03-14")); // newest first
        // the same date again replaces the version
        mvc.perform(post("/api/employers/" + id + "/deductions").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.formatted(310)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deductions.length()").value(2))
                .andExpect(jsonPath("$.deductions[0].pkMonthly").value(310));
        mvc.perform(delete("/api/employers/" + id + "/deductions/" + first).cookie(s).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deductions.length()").value(1));
    }

    @Test
    void aRaiseChangesTheSalaryOfTheBudget() throws Exception {
        Cookie s = demo();
        long base = baseScenarioId(s);
        double before = ((Number) com.jayway.jsonpath.JsonPath.read(mvc.perform(get("/api/scenarios/" + base
                + "/calculation").cookie(s)).andReturn().getResponse().getContentAsString(),
                "$.result.grossMonthly")).doubleValue();
        org.assertj.core.api.Assertions.assertThat(before).isEqualTo(6000.0);

        String employers = mvc.perform(get("/api/employers").cookie(s)).andReturn().getResponse().getContentAsString();
        java.util.List<Number> found = com.jayway.jsonpath.JsonPath.read(employers, "$[?(@.employer.name=='Demo AG')].employer.id");
        long employer = found.get(0).longValue();
        String raise = mvc.perform(post("/api/salary-changes").cookie(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employerId\":%d,\"effectiveOn\":\"2026-01-02\",\"grossMonthly\":6500}"
                        .formatted(employer))).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();
        int raiseId = com.jayway.jsonpath.JsonPath.read(raise, "$.id");
        try {
            mvc.perform(get("/api/scenarios/" + base + "/calculation").cookie(s))
                    .andExpect(jsonPath("$.result.grossMonthly").value(6500));
        } finally {
            // the demo data is shared with the other tests of this class
            mvc.perform(delete("/api/salary-changes/" + raiseId).cookie(s).with(csrf()))
                    .andExpect(status().isNoContent());
        }
    }

    // ---- validation ----

    @Test
    void invalidInputIsRejected() throws Exception {
        Cookie s = demo();
        long base = baseScenarioId(s);
        mvc.perform(post("/api/scenarios/" + base + "/groups").cookie(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/scenarios/" + base + "/savings-targets").cookie(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("[{\"name\":\"A\",\"share\":0.6,\"emergencyFund\":false},{\"name\":\"B\",\"share\":0.6,\"emergencyFund\":false}]"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theRoundingSinkIsSavedCopiedAndUsedByTheSplit() throws Exception {
        Cookie s = demo();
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
            String body = mvc.perform(get("/api/scenarios/" + copy + "/calculation").cookie(s))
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
            mvc.perform(get("/api/scenarios/" + second).cookie(s)).andExpect(status().isOk())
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
            mvc.perform(get("/api/scenarios/" + copy).cookie(s))
                    .andExpect(jsonPath("$.savingsTargets.length()").value(3)); // nothing was replaced
        } finally {
            mvc.perform(delete("/api/scenarios/" + copy).cookie(s).with(csrf()));
            if (second != 0) {
                mvc.perform(delete("/api/scenarios/" + second).cookie(s).with(csrf()));
            }
        }
    }

    private org.springframework.test.web.servlet.ResultActions putTargets(Cookie s, long scenario,
                                                                          String json) throws Exception {
        return mvc.perform(put("/api/scenarios/" + scenario + "/savings-targets").cookie(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static java.math.BigDecimal number(String json, String path) {
        Object value = com.jayway.jsonpath.JsonPath.read(json, path);
        return new java.math.BigDecimal(value.toString());
    }

    @Test
    void savedStartBalanceCannotBeChanged() throws Exception {
        Cookie s = demo();
        long copy = copyScenario(s, "Gesperrt");
        String url = "/api/scenarios/" + copy + "/savings-targets";
        String first = "[{\"name\":\"Reise\",\"share\":1,\"emergencyFund\":false,\"startBalance\":300}]";
        mvc.perform(put(url).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(first))
                .andExpect(status().isOk());
        // same value is fine
        mvc.perform(put(url).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(first))
                .andExpect(status().isOk());
        mvc.perform(put(url).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(first.replace("300", "400")))
                .andExpect(status().isConflict());
        mvc.perform(put(url).cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(first.replace(",\"startBalance\":300", "")))
                .andExpect(status().isConflict());
    }

    @Test
    void savingsEntriesKeepTheirRuleLimitAndStartBalance() throws Exception {
        Cookie s = demo();
        long copy = copyScenario(s, "Mit Regeln");
        // the FIXED entry does not count for the 100 %, the two PERCENT entries must
        mvc.perform(put("/api/scenarios/" + copy + "/savings-targets").cookie(s).with(csrf())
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
        mvc.perform(put("/api/scenarios/" + copy + "/savings-targets").cookie(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[{\"name\":\"A\",\"share\":0.7,\"emergencyFund\":false},{\"name\":\"B\",\"share\":0.2,\"emergencyFund\":false}]"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/scenarios/" + copy + "/calculation").cookie(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.allocations.Reise").value(100.0));
    }

    @Test
    void savingsEntriesKeepTheirNotePerScenario() throws Exception {
        Cookie s = demo();
        long copy = copyScenario(s, "Mit Notiz");
        try {
            mvc.perform(put("/api/scenarios/" + copy + "/savings-targets").cookie(s).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("[{\"name\":\"A\",\"share\":0.5,\"emergencyFund\":false,\"note\":\"  Für die Ferien \"},"
                                    + "{\"name\":\"B\",\"share\":0.5,\"emergencyFund\":false,\"note\":\"   \"}]"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].note").value("Für die Ferien"))
                    .andExpect(jsonPath("$[1].note").doesNotExist());
            mvc.perform(get("/api/scenarios/" + copy).cookie(s)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.savingsTargets[0].note").value("Für die Ferien"));
            // a copy of the budget takes the notes along; without a note in the body the note is cleared
            long second = copyScenarioFrom(s, copy, "Kopie mit Notiz");
            try {
                mvc.perform(get("/api/scenarios/" + second).cookie(s)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.savingsTargets[0].note").value("Für die Ferien"));
            } finally {
                mvc.perform(delete("/api/scenarios/" + second).cookie(s).with(csrf()));
            }
            mvc.perform(put("/api/scenarios/" + copy + "/savings-targets").cookie(s).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("[{\"name\":\"A\",\"share\":1,\"emergencyFund\":false,\"note\":\"" + "x".repeat(501) + "\"}]"))
                    .andExpect(status().isBadRequest());
            mvc.perform(put("/api/scenarios/" + copy + "/savings-targets").cookie(s).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("[{\"name\":\"A\",\"share\":1,\"emergencyFund\":false}]"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].note").doesNotExist());
        } finally {
            mvc.perform(delete("/api/scenarios/" + copy).cookie(s).with(csrf()));
        }
    }

    @Test
    void newGroupsAppearAboveTheSparenGroupWhichStaysLast() throws Exception {
        Cookie s = demo();
        long copy = copyScenario(s, "Gruppen");
        mvc.perform(post("/api/scenarios/" + copy + "/groups").cookie(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Hobby\"}")).andExpect(status().isCreated());
        mvc.perform(post("/api/scenarios/" + copy + "/groups").cookie(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Ferien\",\"sortOrder\":5000}")).andExpect(status().isCreated());
        mvc.perform(get("/api/scenarios/" + copy).cookie(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[-1:].group.kind").value(org.hamcrest.Matchers.contains("SAVINGS")));
    }
}
