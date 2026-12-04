package ch.personalbudget;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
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
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Savings ledger, month-end booking, catch-up, projection and credit curve. A fixed clock plays "today". */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("dev")
@Import(LedgerApiTest.TestClock.class)
class LedgerApiTest {

    /** A clock whose date the tests set. */
    static class MutableClock extends Clock {
        private volatile Instant now = Instant.parse("2026-01-15T10:00:00Z");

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
        MutableClock testClock() {
            return new MutableClock();
        }
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    MockMvc mvc;
    @Autowired
    MutableClock clock;
    @Autowired
    JdbcClient jdbc;
    @Value("${app.demo.username}")
    String demoUser;
    @Value("${app.demo.password}")
    String demoPassword;

    @BeforeEach
    void freshLedger() {
        jdbc.sql("delete from ledger_entry").update();
        clock.setDate("2026-01-15");
    }

    // ---- helpers ----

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

    private long copyScenario(MockHttpSession s, String name) throws Exception {
        String body = mvc.perform(post("/api/scenarios").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"%s\"}".formatted(name))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private void open(MockHttpSession s, String balances) throws Exception {
        mvc.perform(post("/api/ledger/opening").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"balances\":" + balances + "}")).andExpect(status().isCreated());
    }

    private double balance(MockHttpSession s, String fund) throws Exception {
        List<Number> b = JsonPath.read(json(s, "/api/ledger"), "$.state.funds[?(@.name=='" + fund + "')].balance");
        return b.get(0).doubleValue();
    }

    private int count(MockHttpSession s, String filter) throws Exception {
        return ((List<?>) JsonPath.read(json(s, "/api/ledger"), "$.entries[?(" + filter + ")]")).size();
    }

    private double allocation(MockHttpSession s, long scenario, String fund) throws Exception {
        return ((Number) JsonPath.read(json(s, "/api/scenarios/" + scenario + "/calculation"),
                "$.result.allocations." + fund)).doubleValue();
    }

    private String entry(String fund, String kind, String date, String amount) {
        return "{\"fund\":\"%s\",\"kind\":\"%s\",\"date\":\"%s\",\"amount\":%s}".formatted(fund, kind, date, amount);
    }

    private void addEntry(MockHttpSession s, String body, int expected) throws Exception {
        mvc.perform(post("/api/ledger/entries").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().is(expected));
    }

    // ---- start ----

    @Test
    void beforeTheStartNothingCanBeBookedAndTheFundsAreListed() throws Exception {
        MockHttpSession s = login();
        String ledger = json(s, "/api/ledger");
        assertThat((Boolean) JsonPath.read(ledger, "$.state.started")).isFalse();
        List<String> names = JsonPath.read(ledger, "$.state.funds[*].name");
        assertThat(names).containsExactly("Säule 3a", "Notfallkonto", "Anlage Fonds", "Sparkonto");
        mvc.perform(post("/api/ledger/entries").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(entry("Sparkonto", "DEPOSIT", "2026-01-10", "10")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("LEDGER_NOT_STARTED"));
    }

    @Test
    void openingBalancesAreEnteredOnceAndMissingFundsStartAtZero() throws Exception {
        MockHttpSession s = login();
        open(s, "{\"Notfallkonto\":5000,\"Sparkonto\":100}");
        assertThat(balance(s, "Notfallkonto")).isEqualTo(5000.0);
        assertThat(balance(s, "Sparkonto")).isEqualTo(100.0);
        assertThat(balance(s, "Anlage Fonds")).isEqualTo(0.0);
        mvc.perform(post("/api/ledger/opening").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"balances\":{}}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("LEDGER_ALREADY_STARTED"));
    }

    @Test
    void openingRejectsUnknownFundsAndNegativeBalances() throws Exception {
        MockHttpSession s = login();
        mvc.perform(post("/api/ledger/opening").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"balances\":{\"Gibt es nicht\":1}}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("UNKNOWN_FUND"));
        mvc.perform(post("/api/ledger/opening").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"balances\":{\"Sparkonto\":-1}}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("NEGATIVE_BALANCE"));
    }

    // ---- booking ----

    @Test
    void theMonthIsBookedAtItsEndWithTheAmountsOfTheBaseBudget() throws Exception {
        MockHttpSession s = login();
        open(s, "{}");
        long base = baseId(s);

        clock.setDate("2026-01-30");
        assertThat(count(s, "@.kind=='MONTHLY'")).isZero();      // the month is not over yet

        clock.setDate("2026-01-31");
        assertThat(count(s, "@.kind=='MONTHLY'")).isEqualTo(4);  // 3 targets + 3a
        assertThat(balance(s, "Sparkonto")).isCloseTo(allocation(s, base, "Sparkonto"), within(0.01));
        assertThat(balance(s, "Säule 3a")).isCloseTo(105.0, within(0.01));
        // booked on the day itself: not a catch-up
        assertThat(count(s, "@.kind=='MONTHLY' && @.caughtUp==true")).isZero();
    }

    @Test
    void bookedAmountsStayFixedWhenTheBudgetChangesAndNothingIsBookedTwice() throws Exception {
        MockHttpSession s = login();
        open(s, "{}");
        long base = baseId(s);
        clock.setDate("2026-01-31");
        double before = balance(s, "Sparkonto");

        String detail = json(s, "/api/scenarios/" + base);
        long rent = ((Number) JsonPath.read(detail, "$.groups[0].items[0].id")).longValue();
        setRent(s, rent, 1500);
        try {
            assertThat(json(s, "/api/ledger")).isNotNull();       // asks again: still 4 entries
            assertThat(count(s, "@.kind=='MONTHLY'")).isEqualTo(4);
            assertThat(balance(s, "Sparkonto")).isEqualTo(before);
        } finally {
            setRent(s, rent, 1400);
        }
    }

    private void setRent(MockHttpSession s, long itemId, int amount) throws Exception {
        mvc.perform(put("/api/items/" + itemId).session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Miete\",\"amount\":%d,\"timesPerYear\":12,\"kind\":\"FIXED\",\"sharedBy\":1,\"essential\":true}"
                        .formatted(amount))).andExpect(status().isOk());
    }

    @Test
    void missedMonthsAreCaughtUpOnceAndMarked() throws Exception {
        MockHttpSession s = login();
        open(s, "{}");
        clock.setDate("2026-04-02");                              // Jan, Feb and Mar are over
        assertThat(count(s, "@.kind=='MONTHLY'")).isEqualTo(12);
        assertThat(count(s, "@.kind=='MONTHLY' && @.caughtUp==true")).isEqualTo(12);
        assertThat(count(s, "@.kind=='MONTHLY'")).isEqualTo(12);  // a second look books nothing new
        List<String> dates = JsonPath.read(json(s, "/api/ledger"),
                "$.entries[?(@.kind=='MONTHLY' && @.fund=='Sparkonto')].entryDate");
        assertThat(dates).containsExactly("2026-01-31", "2026-02-28", "2026-03-31");
    }

    @Test
    void theLedgerIsTheSourceOfTheEmergencyBalance() throws Exception {
        MockHttpSession s = login();
        open(s, "{\"Notfallkonto\":1234}");
        long base = baseId(s);
        String calc = json(s, "/api/scenarios/" + base + "/calculation");
        assertThat((Boolean) JsonPath.read(calc, "$.emergencyFromLedger")).isTrue();
        assertThat(((Number) JsonPath.read(calc, "$.emergencyBalance")).doubleValue()).isEqualTo(1234.0);

        // a withdrawal lowers the balance the budget works with
        addEntry(s, entry("Notfallkonto", "WITHDRAWAL", "2026-01-15", "234"), 201);
        calc = json(s, "/api/scenarios/" + base + "/calculation");
        assertThat(((Number) JsonPath.read(calc, "$.emergencyBalance")).doubleValue()).isEqualTo(1000.0);
    }

    @Test
    void withoutALedgerTheScenarioValueIsUsed() throws Exception {
        MockHttpSession s = login();
        String calc = json(s, "/api/scenarios/" + baseId(s) + "/calculation");
        assertThat((Boolean) JsonPath.read(calc, "$.emergencyFromLedger")).isFalse();
        assertThat(((Number) JsonPath.read(calc, "$.emergencyBalance")).doubleValue()).isEqualTo(5000.0);
    }

    @Test
    void aFullEmergencyFundGetsNothingBookedAndItsShareGoesToTheOthers() throws Exception {
        MockHttpSession s = login();
        open(s, "{\"Notfallkonto\":1000000}");
        clock.setDate("2026-01-31");
        assertThat(balance(s, "Notfallkonto")).isEqualTo(1000000.0);
        assertThat(balance(s, "Sparkonto")).isGreaterThan(0.0);
        assertThat(balance(s, "Anlage Fonds")).isCloseTo(balance(s, "Sparkonto"), within(0.01));
    }

    // ---- manual entries ----

    @Test
    void depositsWithdrawalsAndCorrectionsChangeTheBalance() throws Exception {
        MockHttpSession s = login();
        open(s, "{\"Sparkonto\":100}");
        addEntry(s, entry("Sparkonto", "DEPOSIT", "2026-01-15", "250"), 201);
        assertThat(balance(s, "Sparkonto")).isEqualTo(350.0);
        addEntry(s, entry("Sparkonto", "WITHDRAWAL", "2026-01-15", "50"), 201);
        assertThat(balance(s, "Sparkonto")).isEqualTo(300.0);
        addEntry(s, entry("Sparkonto", "CORRECTION", "2026-01-15", "-20"), 201);
        assertThat(balance(s, "Sparkonto")).isEqualTo(280.0);
    }

    @Test
    void invalidEntriesAreRejected() throws Exception {
        MockHttpSession s = login();
        open(s, "{\"Sparkonto\":100}");
        addEntry(s, entry("Sparkonto", "WITHDRAWAL", "2026-01-15", "500"), 422);   // would go below 0
        addEntry(s, entry("Sparkonto", "DEPOSIT", "2026-02-01", "10"), 400);       // in the future
        addEntry(s, entry("Sparkonto", "DEPOSIT", "2025-12-31", "10"), 400);       // before the start
        addEntry(s, entry("Gibt es nicht", "DEPOSIT", "2026-01-15", "10"), 400);   // unknown fund
        addEntry(s, entry("Sparkonto", "DEPOSIT", "2026-01-15", "0"), 400);        // not positive
        addEntry(s, entry("Sparkonto", "CORRECTION", "2026-01-15", "0"), 400);     // nothing to correct
        addEntry(s, entry("Sparkonto", "MONTHLY", "2026-01-15", "10"), 400);       // only the app books those
        assertThat(balance(s, "Sparkonto")).isEqualTo(100.0);
    }

    @Test
    void manualEntriesCanBeDeletedButBookedOnesCannot() throws Exception {
        MockHttpSession s = login();
        open(s, "{}");
        clock.setDate("2026-01-31");
        addEntry(s, entry("Sparkonto", "DEPOSIT", "2026-01-31", "40"), 201);
        List<Number> manual = JsonPath.read(json(s, "/api/ledger"), "$.entries[?(@.kind=='DEPOSIT')].id");
        List<Number> monthly = JsonPath.read(json(s, "/api/ledger"), "$.entries[?(@.kind=='MONTHLY')].id");
        mvc.perform(delete("/api/ledger/entries/" + monthly.get(0)).session(s).with(csrf()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("ENTRY_NOT_DELETABLE"));
        mvc.perform(delete("/api/ledger/entries/" + manual.get(0)).session(s).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(count(s, "@.kind=='DEPOSIT'")).isZero();
    }

    @Test
    void theEmergencyBalanceCanBeSetAndBooksTheDifferenceAsACorrection() throws Exception {
        MockHttpSession s = login();
        open(s, "{\"Notfallkonto\":5000}");
        mvc.perform(put("/api/ledger/emergency-balance").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"balance\":4200}")).andExpect(status().isOk());
        assertThat(balance(s, "Notfallkonto")).isEqualTo(4200.0);
        List<Number> corrections = JsonPath.read(json(s, "/api/ledger"),
                "$.entries[?(@.kind=='CORRECTION')].amount");
        assertThat(corrections.get(0).doubleValue()).isEqualTo(-800.0);
        mvc.perform(put("/api/ledger/emergency-balance").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"balance\":-1}")).andExpect(status().isBadRequest());
    }

    // ---- savings chart ----

    @Test
    void historyHasOnePointPerMonthAndTheCurrentMonthIsPartial() throws Exception {
        MockHttpSession s = login();
        open(s, "{\"Sparkonto\":100}");
        clock.setDate("2026-03-10");
        String chart = json(s, "/api/scenarios/" + baseId(s) + "/savings-chart?horizon=THIS_YEAR");
        List<String> months = JsonPath.read(chart, "$.history[*].month");
        assertThat(months).containsExactly("2026-01", "2026-02", "2026-03");
        List<Boolean> partial = JsonPath.read(chart, "$.history[*].partial");
        assertThat(partial).containsExactly(false, false, true);
        // opening 100 plus two booked months, then the partial month shows the same balance as Feb
        List<Number> spar = JsonPath.read(chart, "$.history[*].balances.Sparkonto");
        double perMonth = allocation(s, baseId(s), "Sparkonto");
        assertThat(spar.get(0).doubleValue()).isCloseTo(100.0 + perMonth, within(0.02));       // January booked
        assertThat(spar.get(1).doubleValue()).isCloseTo(100.0 + 2 * perMonth, within(0.02));   // February booked
        assertThat(spar.get(2).doubleValue()).isEqualTo(spar.get(1).doubleValue());           // March: not over
    }

    @Test
    void theProjectionRunsToTheChosenHorizonAndGrows() throws Exception {
        MockHttpSession s = login();
        open(s, "{}");
        clock.setDate("2026-03-10");
        long base = baseId(s);

        String thisYear = json(s, "/api/scenarios/" + base + "/savings-chart?horizon=THIS_YEAR");
        List<String> months = JsonPath.read(thisYear, "$.projection[*].month");
        assertThat(months).hasSize(10).startsWith("2026-03").endsWith("2026-12");

        String nextYear = json(s, "/api/scenarios/" + base + "/savings-chart?horizon=NEXT_YEAR");
        assertThat((List<?>) JsonPath.read(nextYear, "$.projection")).hasSize(22);

        String five = json(s, "/api/scenarios/" + base + "/savings-chart?horizon=FIVE_YEARS");
        List<String> fiveMonths = JsonPath.read(five, "$.projection[*].month");
        assertThat(fiveMonths).hasSize(61).endsWith("2031-03");

        // the first step is one month's allocation on top of the ledger balance
        List<Number> spar = JsonPath.read(thisYear, "$.projection[*].balances.Sparkonto");
        double perMonth = allocation(s, base, "Sparkonto");
        assertThat(spar.get(0).doubleValue()).isCloseTo(balance(s, "Sparkonto") + perMonth, within(0.02));
        assertThat(spar.get(1).doubleValue()).isCloseTo(spar.get(0).doubleValue() + perMonth, within(0.02));
    }

    @Test
    void theProjectionStopsFillingTheEmergencyFundOnceItIsFull() throws Exception {
        MockHttpSession s = login();
        long base = baseId(s);
        // opening just below the target: it may pass the limit in the month it crosses it, then it stays flat
        double target = ((Number) JsonPath.read(json(s, "/api/scenarios/" + base + "/calculation"),
                "$.result.emergencyTarget")).doubleValue();
        open(s, "{\"Notfallkonto\":" + (target - 10) + "}");
        clock.setDate("2026-03-10");
        List<Number> emergency = JsonPath.read(json(s, "/api/scenarios/" + base + "/savings-chart?horizon=THIS_YEAR"),
                "$.projection[*].balances.Notfallkonto");
        assertThat(emergency.get(0).doubleValue()).isGreaterThan(target);
        assertThat(emergency.get(5).doubleValue()).isEqualTo(emergency.get(0).doubleValue());
    }

    @Test
    void withoutALedgerThereIsOnlyAProjectionFromTheScenarioValue() throws Exception {
        MockHttpSession s = login();
        String chart = json(s, "/api/scenarios/" + baseId(s) + "/savings-chart?horizon=THIS_YEAR");
        assertThat((Boolean) JsonPath.read(chart, "$.started")).isFalse();
        assertThat((List<?>) JsonPath.read(chart, "$.history")).isEmpty();
        List<Number> emergency = JsonPath.read(chart, "$.projection[*].balances.Notfallkonto");
        assertThat(emergency.get(0).doubleValue()).isGreaterThan(5000.0);
    }

    @Test
    void aCreditThatStartsInsideTheHorizonLowersTheProjectionFromThatMonth() throws Exception {
        MockHttpSession s = login();
        open(s, "{}");
        long sc = copyScenario(s, "Ledger Kredit");
        // 1200 drawn, no interest, 12 months: payment 100 from June 2026 on
        String created = mvc.perform(post("/api/credits").session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"Start im Juni","yearlyRate":0,"repaymentStart":"2026-06-01","runtimeMonths":12,
                         "essential":false,"accountId":null,
                         "draws":[{"date":"2026-01-10","amount":1200}]}""")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/scenarios/" + sc + "/credits").session(s).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"creditId\":%s}".formatted((Object) JsonPath.read(created, "$.credit.id"))))
                .andExpect(status().isNoContent());
        clock.setDate("2026-03-10");
        List<Number> spar = JsonPath.read(json(s, "/api/scenarios/" + sc + "/savings-chart?horizon=THIS_YEAR"),
                "$.projection[*].balances.Sparkonto");
        double may = spar.get(2).doubleValue() - spar.get(1).doubleValue();   // Mar=0, Apr=1, May=2, Jun=3
        double june = spar.get(3).doubleValue() - spar.get(2).doubleValue();
        assertThat(may - june).isCloseTo(25.0, within(0.02));                  // 100 less, a quarter goes to Sparkonto
    }

    // ---- credit curve ----

    @Test
    void creditCurveGrowsThenFallsToZero() throws Exception {
        MockHttpSession s = login();
        String created = mvc.perform(post("/api/credits").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Kurvenkredit","yearlyRate":0,"repaymentStart":"2060-01-01","runtimeMonths":12,
                                 "essential":false,"accountId":null,
                                 "draws":[{"date":"2059-01-15","amount":12000}]}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.credit.id")).longValue();
        String curve = json(s, "/api/credits/" + id + "/curve");
        assertThat((String) JsonPath.read(curve, "$.repaymentStart")).isEqualTo("2060-01");
        assertThat(((Number) JsonPath.read(curve, "$.monthlyPayment")).doubleValue()).isEqualTo(1000.0);
        List<String> months = JsonPath.read(curve, "$.points[*].month");
        assertThat(months).hasSize(25).startsWith("2059-01").endsWith("2061-01");
        List<Number> balance = JsonPath.read(curve, "$.points[*].balance");
        assertThat(balance.get(12).doubleValue()).isEqualTo(12000.0);          // at the repayment start
        assertThat(balance.get(24).doubleValue()).isEqualTo(0.0);
        mvc.perform(get("/api/credits/999999/curve").session(s)).andExpect(status().isNotFound());
    }

    @Test
    void theLedgerNeedsALogin() throws Exception {
        mvc.perform(get("/api/ledger")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/scenarios/1/savings-chart")).andExpect(status().isUnauthorized());
    }

    @SuppressWarnings("unused")
    private static final Map<String, String> UNUSED = Map.of();

    // ---- new balance of one fund ----

    private void setBalance(MockHttpSession s, String fund, String balance, int expected) throws Exception {
        mvc.perform(put("/api/ledger/balance").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"fund\":\"%s\",\"balance\":%s}".formatted(fund, balance))).andExpect(status().is(expected));
    }

    @Test
    void aNewBalanceIsBookedAsDepositOrWithdrawalDependingOnTheDifference() throws Exception {
        MockHttpSession s = login();
        open(s, "{\"Sparkonto\":100}");
        setBalance(s, "Sparkonto", "160", 200);
        assertThat(balance(s, "Sparkonto")).isEqualTo(160.0);
        assertThat(count(s, "@.kind=='DEPOSIT' && @.fund=='Sparkonto' && @.amount==60")).isEqualTo(1);
        setBalance(s, "Sparkonto", "40", 200);
        assertThat(balance(s, "Sparkonto")).isEqualTo(40.0);
        assertThat(count(s, "@.kind=='WITHDRAWAL' && @.fund=='Sparkonto' && @.amount==-120")).isEqualTo(1);
        // the same balance again books nothing
        setBalance(s, "Sparkonto", "40", 200);
        assertThat(count(s, "@.fund=='Sparkonto' && (@.kind=='DEPOSIT' || @.kind=='WITHDRAWAL')")).isEqualTo(2);
    }

    @Test
    void aNewBalanceNeedsAStartedLedgerAKnownFundAndNoNegativeAmount() throws Exception {
        MockHttpSession s = login();
        setBalance(s, "Sparkonto", "10", 409);
        open(s, "{}");
        setBalance(s, "Gibt es nicht", "10", 400);
        setBalance(s, "Sparkonto", "-1", 400);
    }

    @Test
    void positionsWithAStartBalanceOpenWithIt() throws Exception {
        MockHttpSession s = login();
        open(s, "{}");   // nothing listed: the emergency fund starts with its tracked balance of the budget (5000)
        assertThat(balance(s, "Notfallkonto")).isEqualTo(5000.0);
        assertThat(balance(s, "Sparkonto")).isEqualTo(0.0);
    }
}
