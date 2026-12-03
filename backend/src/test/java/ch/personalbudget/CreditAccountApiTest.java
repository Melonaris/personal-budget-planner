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
            {"name":"%s","yearlyRate":0,"repaymentStart":"2060-01-01","runtimeMonths":12,"active":%s,
             "autoActivate":false,"essential":false,"accountId":%s,
             "draws":[{"date":"2059-01-15","amount":12000}]}""";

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

    private long createAccount(MockHttpSession s, String name, String kind) throws Exception {
        String body = mvc.perform(post("/api/accounts").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"%s\",\"bank\":\"Testbank\",\"kind\":\"%s\"}".formatted(name, kind)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private long createCredit(MockHttpSession s, long scenario, String name, boolean active, String accountId)
            throws Exception {
        String body = mvc.perform(post("/api/scenarios/" + scenario + "/credits").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(CREDIT.formatted(name, active, accountId)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.credit.id")).longValue();
    }

    private double costs(MockHttpSession s, long scenario) throws Exception {
        return ((Number) JsonPath.read(json(s, "/api/scenarios/" + scenario + "/calculation"), "$.result.costsTotal"))
                .doubleValue();
    }

    // ---- credits ----

    @Test
    void creditShowsItsCalculatedPaymentAndStartsInactive() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Kredit Anzeige");
        mvc.perform(post("/api/scenarios/" + sc + "/credits").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(CREDIT.formatted("Darlehen A", false, null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.summary.monthlyPayment").value(1000.00))
                .andExpect(jsonPath("$.summary.totalDrawn").value(12000))
                .andExpect(jsonPath("$.summary.months").value(12))
                .andExpect(jsonPath("$.countsNow").value(false));
    }

    @Test
    void activeCreditIsAnExtraCostLineAndInactiveOneIsNot() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Kredit Kosten");
        double before = costs(s, sc);

        long credit = createCredit(s, sc, "Darlehen B", true, null);
        assertThat(costs(s, sc)).isCloseTo(before + 1000, within(0.01));
        mvc.perform(get("/api/scenarios/" + sc + "/calculation").session(s))
                .andExpect(jsonPath("$.result.groupTotals.Darlehen").value(1000.00));

        mvc.perform(put("/api/credits/" + credit).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(CREDIT.formatted("Darlehen B", false, null)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.countsNow").value(false));
        assertThat(costs(s, sc)).isCloseTo(before, within(0.01));
    }

    @Test
    void aDrawAfterTheRepaymentStartIsRejected() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Kredit Fehler");
        String bad = CREDIT.replace("2059-01-15", "2060-06-15").formatted("Zu spaet", false, null);
        mvc.perform(post("/api/scenarios/" + sc + "/credits").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(bad))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("DRAW_AFTER_REPAYMENT_START"));
    }

    @Test
    void copyingAScenarioCopiesItsCredits() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Kredit Quelle");
        createCredit(s, sc, "Darlehen C", true, null);
        String copyBody = mvc.perform(post("/api/scenarios").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Kredit Kopie\",\"copyFromId\":%d}".formatted(sc)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long copy = ((Number) JsonPath.read(copyBody, "$.id")).longValue();
        String credits = json(s, "/api/scenarios/" + copy + "/credits");
        assertThat((List<?>) JsonPath.read(credits, "$")).hasSize(1);
        assertThat((String) JsonPath.read(credits, "$[0].credit.name")).isEqualTo("Darlehen C");
        assertThat((Number) JsonPath.read(credits, "$[0].draws.length()")).isEqualTo(1);
    }

    @Test
    void creditNamesAreUniquePerScenario() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Kredit Name");
        createCredit(s, sc, "Doppelt", false, null);
        mvc.perform(post("/api/scenarios/" + sc + "/credits").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(CREDIT.formatted("Doppelt", false, null)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("NAME_EXISTS"));
    }

    // ---- accounts ----

    @Test
    void accountsCanBeCreatedRenamedAndDeleted() throws Exception {
        MockHttpSession s = login();
        long id = createAccount(s, "Konto Eins", "EXPENSES");
        mvc.perform(post("/api/accounts").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Konto Eins\",\"kind\":\"SAVINGS\"}"))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/accounts/" + id).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Konto Zwei\",\"bank\":\"\",\"kind\":\"SAVINGS\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Konto Zwei"))
                .andExpect(jsonPath("$.bank").doesNotExist());
        mvc.perform(post("/api/accounts").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"X\",\"kind\":\"BOGUS\"}")).andExpect(status().isBadRequest());
        mvc.perform(delete("/api/accounts/" + id).session(s).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(delete("/api/accounts/" + id).session(s).with(csrf())).andExpect(status().isNotFound());
    }

    @Test
    void anUnknownAccountCannotBeAssigned() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Konto Unbekannt");
        mvc.perform(post("/api/scenarios/" + sc + "/credits").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(CREDIT.formatted("Foo", false, "999999")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("UNKNOWN_ACCOUNT"));
    }

    @Test
    void transferSummaryGroupsItemsCreditsAndSavingsByAccount() throws Exception {
        MockHttpSession s = login();
        long sc = copyScenario(s, "Konto Transfer");
        long account = createAccount(s, "Ausgabenkonto", "EXPENSES");

        // rent (1400 per month in the demo data) goes to the account, and so does an active credit
        String detail = json(s, "/api/scenarios/" + sc);
        long rent = ((Number) JsonPath.read(detail, "$.groups[0].items[0].id")).longValue();
        mvc.perform(put("/api/items/" + rent).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Miete\",\"amount\":1400,\"timesPerYear\":12,\"kind\":\"FIXED\","
                                + "\"sharedBy\":1,\"accountId\":%d}".formatted(account)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accountId").value(account));
        createCredit(s, sc, "Darlehen D", true, String.valueOf(account));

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
        long sc = copyScenario(s, "Konto Loeschen");
        long account = createAccount(s, "Wegwerfkonto", "SAVINGS");
        long credit = createCredit(s, sc, "Darlehen E", false, String.valueOf(account));
        mvc.perform(delete("/api/accounts/" + account).session(s).with(csrf())).andExpect(status().isNoContent());
        String credits = json(s, "/api/scenarios/" + sc + "/credits");
        assertThat(((Number) JsonPath.read(credits, "$[0].credit.id")).longValue()).isEqualTo(credit);
        assertThat((Object) JsonPath.read(credits, "$[0].credit.accountId")).isNull();
    }
}
