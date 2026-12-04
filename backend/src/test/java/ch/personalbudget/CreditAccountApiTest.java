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

/** Credits and accounts through the API, against a real PostgreSQL. Demo data only. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("dev")
class CreditAccountApiTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    MockMvc mvc;
    @Value("${app.demo.username}")
    String demoUser;
    @Value("${app.demo.password}")
    String demoPassword;

    // The dates lie far in the future so the tests do not depend on today's date.
    // 12 000 drawn, no interest, 12 months -> payment 1000.00
    private static final String CREDIT = """
            {"name":"%s","yearlyRate":0,"interestFrom":null,"repaymentStart":"2060-01-01","runtimeMonths":12,
             "essential":false,"accountId":%s,"draws":[{"date":"2059-01-15","amount":12000}]}""";
    private static final String STARTED = CREDIT.replace("2060-01-01", "2020-01-01").replace("2059", "2019")
            .replace("\"runtimeMonths\":12", "\"runtimeMonths\":1200");

    private MockHttpSession login() throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(demoUser, demoPassword))).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private long copyScenario(MockHttpSession s, String name) throws Exception {
        String body = mvc.perform(post("/api/scenarios").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"%s\"}".formatted(name))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private String json(MockHttpSession s, String url) throws Exception {
        return mvc.perform(get(url).session(s)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
    }

    private long createAccount(MockHttpSession s, String name) throws Exception {
        String body = mvc.perform(post("/api/accounts").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"%s\",\"bank\":\"Testbank\"}".formatted(name)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private long createCredit(MockHttpSession s, String name, String accountId) throws Exception {
        return createCredit(s, CREDIT.formatted(name, accountId));
    }

    private long createCredit(MockHttpSession s, String json) throws Exception {
        String body = mvc.perform(post("/api/credits").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.credit.id")).longValue();
    }

    private void add(MockHttpSession s, long scenario, long credit, int expected) throws Exception {
        mvc.perform(post("/api/scenarios/" + scenario + "/credits").session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"creditId\":%d}".formatted(credit)))
                .andExpect(status().is(expected));
    }

    private void switchTo(MockHttpSession s, long scenario, long credit, boolean active, int expected) throws Exception {
        mvc.perform(put("/api/scenarios/" + scenario + "/credits/" + credit).session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":%s}".formatted(active)))
                .andExpect(status().is(expected));
    }

    private void paidOff(MockHttpSession s, long credit, boolean paidOff) throws Exception {
        mvc.perform(put("/api/credits/" + credit + "/paid-off").session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"paidOff\":%s}".formatted(paidOff)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.finished").value(paidOff));
    }

    private List<String> creditsOf(MockHttpSession s, long scenario) throws Exception {
        return JsonPath.read(json(s, "/api/scenarios/" + scenario), "$.credits[*].credit.name");
    }

    private long baseId(MockHttpSession s) throws Exception {
        List<Number> ids = JsonPath.read(json(s, "/api/scenarios"), "$[?(@.isBase==true)].id");
        return ids.getFirst().longValue();
    }

    private double costs(MockHttpSession s, long scenario) throws Exception {
        return ((Number) JsonPath.read(json(s, "/api/scenarios/" + scenario + "/calculation"), "$.result.costsTotal"))
                .doubleValue();
    }

    // ---- credits ----

    @Test
    void creditShowsItsCalculatedPayment() throws Exception {
        MockHttpSession s = login();
        mvc.perform(post("/api/credits").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(CREDIT.formatted("Kredit A", null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.summary.monthlyPayment").value(1000.00))
                .andExpect(jsonPath("$.summary.totalDrawn").value(12000))
                .andExpect(jsonPath("$.summary.months").value(12))
                .andExpect(jsonPath("$.lastPayment").value("2060-12"))
                .andExpect(jsonPath("$.finished").value(false));
    }

    @Test
    void aCreditCountsOnlyInTheScenarioWhereItIsSwitchedOnAndAsOftenAsWanted() throws Exception {
        MockHttpSession s = login();
        long with = copyScenario(s, "Kredit Kosten");
        long without = copyScenario(s, "Kredit ohne");
        double before = costs(s, with);
        long credit = createCredit(s, "Kredit B", null);
        add(s, with, credit, 204);
        add(s, with, credit, 204); // adding it again changes nothing
        assertThat(creditsOf(s, with)).containsExactly("Kredit B");
        assertThat(costs(s, with)).isCloseTo(before, within(0.01)); // the repayment has not started

        for (int i = 0; i < 2; i++) {
            switchTo(s, with, credit, true, 204);
            assertThat(costs(s, with)).isCloseTo(before + 1000, within(0.01));
            mvc.perform(get("/api/scenarios/" + with + "/calculation").session(s))
                    .andExpect(jsonPath("$.result.groupTotals.Kredite").value(1000.00))
                    .andExpect(jsonPath("$.creditsTotal").value(1000.00));
            switchTo(s, with, credit, false, 204);
            assertThat(costs(s, with)).isCloseTo(before, within(0.01));
        }
        assertThat(costs(s, without)).isCloseTo(before, within(0.01));
        switchTo(s, without, credit, true, 404); // never added there

        mvc.perform(delete("/api/scenarios/" + with + "/credits/" + credit).session(s).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(creditsOf(s, with)).isEmpty();
        assertThat(json(s, "/api/credits")).contains("Kredit B"); // removed from the budget, not deleted
    }

    @Test
    void theBaseScenarioHasNoSwitchesAndCountsACreditByItsDates() throws Exception {
        MockHttpSession s = login();
        long base = baseId(s);
        double before = costs(s, base);
        long later = createCredit(s, "Basis spaeter", null);
        long running = createCredit(s, STARTED.formatted("Basis laeuft", null));
        add(s, base, later, 204);
        assertThat(costs(s, base)).isCloseTo(before, within(0.01));
        add(s, base, running, 204);
        assertThat(costs(s, base)).isCloseTo(before + 10, within(0.01)); // 12 000 over 1200 months
        switchTo(s, base, later, true, 400);
        switchTo(s, base, running, false, 400);

        // deleting a credit takes it out of every budget
        mvc.perform(delete("/api/credits/" + later).session(s).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(delete("/api/credits/" + running).session(s).with(csrf())).andExpect(status().isNoContent());
        assertThat(creditsOf(s, base)).isEmpty();
        assertThat(costs(s, base)).isCloseTo(before, within(0.01));
    }

    @Test
    void inTheBaseScenarioPositionsAndGroupsCannotBeSwitchedOff() throws Exception {
        MockHttpSession s = login();
        String detail = json(s, "/api/scenarios/" + baseId(s));
        long group = ((Number) JsonPath.read(detail, "$.groups[0].group.id")).longValue();
        long item = ((Number) JsonPath.read(detail, "$.groups[0].items[0].id")).longValue();
        mvc.perform(put("/api/groups/" + group).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Fixkosten\",\"active\":false}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("BASE_SCENARIO_HAS_NO_SWITCHES"));
        String body = "{\"name\":\"Miete\",\"amount\":1400,\"active\":false}";
        mvc.perform(put("/api/items/" + item).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/groups/" + group + "/items").session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        assertThat(json(s, "/api/scenarios/" + baseId(s))).isEqualTo(detail);
    }

    @Test
    void aPaidOffCreditLeavesEveryBudgetAndComesBackWhenTakenBack() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Kredit abbezahlt");
        long credit = createCredit(s, "Kredit P", null);
        add(s, sc, credit, 204);
        switchTo(s, sc, credit, true, 204);
        double with = costs(s, sc);

        paidOff(s, credit, true);
        assertThat(creditsOf(s, sc)).isEmpty();
        assertThat(costs(s, sc)).isCloseTo(with - 1000, within(0.01));
        add(s, copyScenario(s, "Kredit abbezahlt 2"), credit, 409);

        paidOff(s, credit, false);
        assertThat(creditsOf(s, sc)).containsExactly("Kredit P");
        assertThat(costs(s, sc)).isCloseTo(with, within(0.01));
    }

    @Test
    void aDrawAfterTheRepaymentStartIsRejected() throws Exception {
        MockHttpSession s = login();
        String bad = CREDIT.replace("2059-01-15", "2060-06-15").formatted("Zu spaet", null);
        mvc.perform(post("/api/credits").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(bad))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("DRAW_AFTER_REPAYMENT_START"));
    }

    @Test
    void aCopiedScenarioUsesTheSameCreditsWithTheirSwitches() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Kredit Quelle");
        long credit = createCredit(s, "Kredit C", null);
        add(s, sc, credit, 204);
        switchTo(s, sc, credit, true, 204);
        String copyBody = mvc.perform(post("/api/scenarios").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Kredit Kopie\",\"copyFromId\":%d}".formatted(sc)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long copy = ((Number) JsonPath.read(copyBody, "$.id")).longValue();
        String detail = json(s, "/api/scenarios/" + copy);
        assertThat(((Number) JsonPath.read(detail, "$.credits[0].credit.id")).longValue()).isEqualTo(credit);
        assertThat((Boolean) JsonPath.read(detail, "$.credits[0].active")).isTrue();
        // the switches are independent from then on
        switchTo(s, copy, credit, false, 204);
        assertThat((Boolean) JsonPath.read(json(s, "/api/scenarios/" + sc), "$.credits[0].active")).isTrue();
    }

    @Test
    void creditNamesAreUnique() throws Exception {
        MockHttpSession s = login();
        createCredit(s, "Doppelt", null);
        mvc.perform(post("/api/credits").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(CREDIT.formatted("Doppelt", null)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("NAME_EXISTS"));
    }

    // ---- accounts ----

    @Test
    void accountsCanBeCreatedRenamedAndDeleted() throws Exception {
        MockHttpSession s = login();
        long id = createAccount(s, "Konto Eins");
        mvc.perform(post("/api/accounts").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Konto Eins\"}"))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/accounts/" + id).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Konto Zwei\",\"bank\":\"\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Konto Zwei"))
                .andExpect(jsonPath("$.bank").doesNotExist());
        mvc.perform(post("/api/accounts").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\" \"}")).andExpect(status().isBadRequest());
        mvc.perform(delete("/api/accounts/" + id).session(s).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(delete("/api/accounts/" + id).session(s).with(csrf())).andExpect(status().isNotFound());
    }

    @Test
    void anUnknownAccountCannotBeAssigned() throws Exception {
        MockHttpSession s = login();
        mvc.perform(post("/api/credits").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(CREDIT.formatted("Foo", "999999")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("UNKNOWN_ACCOUNT"));
    }

    @Test
    void transferSummaryGroupsItemsCreditsAndSavingsByAccount() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Konto Transfer");
        long account = createAccount(s, "Ausgabenkonto");

        // rent (1400 per month in the demo data) goes to the account, and so does an active credit
        String detail = json(s, "/api/scenarios/" + sc);
        long rent = ((Number) JsonPath.read(detail, "$.groups[0].items[0].id")).longValue();
        mvc.perform(put("/api/items/" + rent).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Miete\",\"amount\":1400,\"timesPerYear\":12,\"kind\":\"FIXED\","
                                + "\"sharedBy\":1,\"accountId\":%d}".formatted(account)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accountId").value(account));
        long credit = createCredit(s, "Kredit D", String.valueOf(account));
        add(s, sc, credit, 204);
        switchTo(s, sc, credit, true, 204);

        String transfers = json(s, "/api/scenarios/" + sc + "/transfers");
        List<Number> totals = JsonPath.read(transfers, "$[?(@.name=='Ausgabenkonto')].total");
        assertThat(totals).hasSize(1);
        assertThat(totals.get(0).doubleValue()).isCloseTo(2400.0, within(0.01));
        List<String> kinds = JsonPath.read(transfers, "$[?(@.name=='Ausgabenkonto')].lines[*].kind");
        assertThat(kinds).containsExactlyInAnyOrder("ITEM", "CREDIT");
        // everything without an account is collected in one entry without id
        List<Object> unassigned = JsonPath.read(transfers, "$[?(@.accountId==null)]");
        assertThat(unassigned).hasSize(1);
    }

    @Test
    void deletingAnAccountOnlyClearsTheLinks() throws Exception {
        MockHttpSession s = login();
        long account = createAccount(s, "Wegwerfkonto");
        long credit = createCredit(s, "Kredit E", String.valueOf(account));
        mvc.perform(delete("/api/accounts/" + account).session(s).with(csrf())).andExpect(status().isNoContent());
        List<Object> accountIds = JsonPath.read(json(s, "/api/credits"),
                "$[?(@.credit.id==%d)].credit.accountId".formatted(credit));
        assertThat(accountIds).hasSize(1).containsOnlyNulls();
    }
}
