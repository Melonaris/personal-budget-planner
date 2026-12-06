package ch.personalbudget.tax;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.ScenarioSettings;
import ch.personalbudget.data.Rows.TaxTableRow;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.data.SettingsRepo;
import ch.personalbudget.service.CalculationService;
import ch.personalbudget.tax.EstvClient.EstvException;
import ch.personalbudget.tax.EstvClient.Location;
import ch.personalbudget.tax.EstvClient.TaxRequest;
import ch.personalbudget.tax.EstvClient.TaxResult;
import ch.personalbudget.tax.EstvClient.TooManyRequests;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The fetch job, the retry rule, the estimate and the wealth, against a real database and a fake ESTV. */
@SpringBootTest
@Testcontainers
@ActiveProfiles("dev")
class TaxFetchServiceTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    PeopleRepo people;
    @Autowired
    SettingsRepo settings;
    @Autowired
    ScenarioRepo scenarios;
    @Autowired
    TaxProfileService profiles;
    @Autowired
    CalculationService calculation;
    @Autowired
    WealthService wealth;
    @Autowired
    JdbcClient jdbc;

    /** Answers like the ESTV: tax = net income / 10, so every test can check which net income was sent. */
    static class FakeEstv implements EstvClient {
        final List<TaxRequest> requests = new ArrayList<>();
        final List<String> searches = new ArrayList<>();
        final Queue<EstvException> failures = new LinkedList<>();
        List<Location> locations = List.of(new Location("888700000", "Mels", "SG", "8887"));
        boolean available = true;
        java.util.function.Function<BigDecimal, BigDecimal> wealthTaxOf = w -> w.divide(BigDecimal.valueOf(100), 0,
                java.math.RoundingMode.HALF_UP);

        @Override
        public List<Location> searchLocation(String search, int taxYear) {
            searches.add(search);
            return locations;
        }

        @Override
        public TaxResult calculate(TaxRequest request) throws EstvException {
            EstvException failure = failures.poll();
            if (failure != null) {
                throw failure;
            }
            requests.add(request);
            return new TaxResult(request.netIncome1().divide(BigDecimal.TEN, 0, java.math.RoundingMode.HALF_UP),
                    available, wealthTaxOf.apply(request.wealth()));
        }
    }

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-03T10:00:00Z");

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

    private static final List<BigDecimal> THREE_STEPS = TaxFetchService.steps(65000, 70000, 2500);

    private final FakeEstv estv = new FakeEstv();
    private final MutableClock clock = new MutableClock();
    private final List<Duration> sleeps = new ArrayList<>();
    private ScenarioRow base;

    private static final List<BigDecimal> WEALTH_STEPS = TaxFetchService.steps(20000, 60000, 20000);

    private TaxFetchService service() {
        return service(estv);
    }

    private TaxFetchService service(EstvClient client) {
        return service(client, 61);
    }

    private TaxFetchService service(EstvClient client, int perHour) {
        return new TaxFetchService(client, people, scenarios, profiles, clock,
                new RequestBudget(people, clock, perHour), true, THREE_STEPS, WEALTH_STEPS, new FetchThrottle(Duration.ofSeconds(5), Duration.ofMinutes(5), 10),
                sleeps::add, Duration.ofHours(6), Duration.ofDays(14));
    }

    @BeforeEach
    void reset() {
        jdbc.sql("delete from tax_table where origin='AUTO'").update();
        jdbc.sql("delete from wealth_table where status<>'OK'").update();
        jdbc.sql("delete from estv_request").update();
        jdbc.sql("update municipality set estv_id=null").update();
        jdbc.sql("delete from ledger_entry").update();
        settings.setBirthday(null);
        base = scenarios.findBase().orElseThrow();
    }

    private TaxTableRow table() {
        TaxProfile p = profiles.profile(scenarios.findBase().orElseThrow());
        return people.findTaxTable(base.municipalityId(), base.year(), p.hash()).orElseThrow();
    }

    // ---- the fetch ----

    @Test
    void fetchesOneTaxPerNetIncomeStep() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        service().checkUser(false);

        assertThat(table().status()).isEqualTo("OK");
        var rows = people.taxRowsOf(table().id());
        assertThat(rows).extracting(r -> r.income().intValue()).containsExactly(65000, 67500, 70000);
        // the net income step is sent as it is and the answer is stored under the same step
        TaxRequest first = estv.requests.get(0);
        assertThat(first.netIncome1()).isEqualByComparingTo("65000");
        assertThat(rows.get(0).tax()).isEqualByComparingTo("6500"); // fake: net / 10
        assertThat(estv.requests).extracting(r -> r.netIncome1().intValue()).containsExactly(65000, 67500, 70000);
        assertThat(first.age1()).isEqualTo(27); // 2026 - 1999
        assertThat(first.relationship()).isEqualTo(1);
        assertThat(first.confession1()).isEqualTo(4); // konfessionslos
        assertThat(first.childAges()).isEmpty();
        assertThat(first.wealth()).isEqualByComparingTo("0");
        assertThat(first.taxYear()).isEqualTo(2026);
        // the table is now offered to the calculation, without an estimate warning
        assertThat(calculation.calculate(base.id()).warnings()).noneMatch(w -> w.startsWith("TAX_ESTIMATED"));
    }

    @Test
    void theLocationIsLookedUpOnceAndSaved() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        service().checkUser(false);
        assertThat(estv.searches).containsExactly("Mels");
        assertThat(people.findMunicipality(base.municipalityId()).orElseThrow().estvId())
                .isEqualTo("888700000");
        assertThat(estv.requests).allMatch(r -> r.locationId().equals("888700000"));
    }

    @Test
    void pausesBetweenRequestsButNotBeforeTheFirst() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        service().checkUser(false);
        // 1 location search + 3 tax requests = 4 requests, 3 pauses of 5 seconds
        assertThat(sleeps).containsExactly(Duration.ofSeconds(5), Duration.ofSeconds(5), Duration.ofSeconds(5));
    }

    @Test
    void withoutBirthdayNothingIsSentAndTheTableWaits() {
        service().checkUser(false);
        assertThat(estv.requests).isEmpty();
        assertThat(estv.searches).isEmpty();
        assertThat(table().status()).isEqualTo("FETCHING");
        assertThat(table().lastError()).isEqualTo(TaxFetchService.NO_BIRTHDAY);
        // a missing birthday costs no request, so the next check tries again at once
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        service().checkUser(false);
        assertThat(table().status()).isEqualTo("OK");
    }

    @Test
    void anIncompleteTableIsNotUsedAndTheJobContinuesWhereItStopped() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        // location ok, step 1 and 2 ok, step 3 fails three times in a row
        FakeEstv failing = new FakeEstv() {
            int calls;

            @Override
            public TaxResult calculate(TaxRequest request) throws EstvException {
                if (++calls > 2 && calls <= 5) {
                    throw new EstvException("boom");
                }
                return super.calculate(request);
            }
        };
        service(failing).checkUser(false);

        assertThat(table().status()).isEqualTo("FETCHING");
        assertThat(table().failures()).isEqualTo(1);
        assertThat(table().lastError()).isEqualTo(TaxFetchService.ESTV_ERROR);
        assertThat(people.taxRowsOf(table().id())).hasSize(2);
        // not offered while incomplete: no exact table, and the calculation uses the estimate
        assertThat(calculation.calculate(base.id()).warnings()).contains("TAX_ESTIMATED:2026");

        // too early for an automatic retry, a forced retry continues with the missing step only
        service().checkUser(false);
        assertThat(estv.requests).isEmpty();
        service().checkUser(true);
        assertThat(estv.requests).extracting(r -> r.netIncome1().intValue()).hasSize(1);
        assertThat(table().status()).isEqualTo("OK");
        assertThat(people.taxRowsOf(table().id())).hasSize(3);
    }

    @Test
    void tooManyRequestsSlowsDownAndHonoursRetryAfter() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        estv.failures.add(new TooManyRequests("429", 30));
        service().checkUser(false);
        assertThat(table().status()).isEqualTo("OK");
        // search, then the first calculation fails: the next pause is the longer of 2 x 5 s and Retry-After 30 s
        assertThat(sleeps).contains(Duration.ofSeconds(30));
    }

    @Test
    void stopsAfterThreeFailuresInARowAndRetriesLater() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        for (int i = 0; i < 5; i++) {
            estv.failures.add(new TooManyRequests("429", 0));
        }
        service().checkUser(false);
        assertThat(table().status()).isEqualTo("FETCHING");
        assertThat(table().lastError()).isEqualTo(TaxFetchService.TOO_MANY_REQUESTS);
        assertThat(table().failures()).isEqualTo(1);
        assertThat(estv.requests).isEmpty();
        assertThat(estv.failures).hasSize(2); // exactly 3 attempts were made
        // the delay doubled on every refusal: 5 -> 10 -> 20 -> 40
        assertThat(sleeps).containsExactly(Duration.ofSeconds(5), Duration.ofSeconds(10), Duration.ofSeconds(20));

        // before the retry time nothing happens, afterwards the job tries again
        estv.failures.clear();
        service().checkUser(false);
        assertThat(estv.requests).isEmpty();
        clock.now = clock.now.plus(Duration.ofHours(7));
        service().checkUser(false);
        assertThat(table().status()).isEqualTo("OK");
    }

    @Test
    void aYearThatIsNotPublishedYetStoresNothingAndIsRetriedAboutTwiceAMonth() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        estv.available = false;
        service().checkUser(false);
        assertThat(table().status()).isEqualTo("FETCHING");
        assertThat(table().lastError()).isEqualTo(TaxFetchService.YEAR_NOT_AVAILABLE);
        assertThat(people.taxRowsOf(table().id())).isEmpty();
        assertThat(table().failures()).isZero(); // not a failure of ours

        int before = estv.requests.size();
        clock.now = clock.now.plus(Duration.ofDays(13));
        service().checkUser(false);
        assertThat(estv.requests).hasSize(before); // still waiting

        clock.now = clock.now.plus(Duration.ofDays(2));
        estv.available = true;
        service().checkUser(false);
        assertThat(table().status()).isEqualTo("OK"); // the check ends by itself once the table exists
        int after = estv.requests.size();
        service().checkUser(false);
        assertThat(estv.requests).hasSize(after);
    }

    @Test
    void anUnclearLocationIsReportedAndNothingIsFetched() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        estv.locations = List.of();
        service().checkUser(false);
        assertThat(table().lastError()).isEqualTo(TaxFetchService.LOCATION_NOT_FOUND);

        estv.locations = List.of(new Location("1", "Mels", "SG", "8887"), new Location("2", "Mels", "SG", "8888"));
        service().checkUser(true);
        assertThat(table().lastError()).isEqualTo(TaxFetchService.LOCATION_AMBIGUOUS);
        assertThat(estv.requests).isEmpty();
    }

    @Test
    void theCantonAndTheExactNameNarrowDownTheLocation() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        estv.locations = List.of(new Location("1", "Mels", "SG", "8887"), new Location("2", "Mels", "BE", "3000"),
                new Location("3", "Melsbach", "SG", "9999"));
        service().checkUser(false);
        assertThat(table().status()).isEqualTo("OK");
        assertThat(estv.requests).allMatch(r -> r.locationId().equals("1"));
    }

    // ---- the estimate ----

    @Test
    void whileTheExactTableIsMissingTheLatestCompleteOneOfTheSameHouseholdIsUsedAndMarked() {
        // the demo table (2026) is complete; a birthday changes the profile, so the exact table is missing
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        var calc = calculation.calculate(base.id());
        assertThat(calc.warnings()).contains("TAX_ESTIMATED:2026");
        assertThat(calc.result().taxYearly()).isEqualByComparingTo("7020"); // the demo table's tax on the net 64217.40
    }

    @Test
    void aDifferentHouseholdGetsNoEstimate() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        ScenarioRow r = base;
        scenarios.update(r.id(), new ScenarioSettings(r.name(), r.employerId(), r.year(), r.yearFollowsCurrent(), r.municipalityId(),
                r.taxCivilStatus(), r.taxDenomination(), 2, r.taxWealth(), r.safetyMargin(),
                r.homeofficeDays(), r.holidayWeeks(), r.savingsThreshold(), r.pillar3aYearly(), r.emergencyMonths(),
                r.emergencyBalance()));
        try {
            assertThatThrownBy(() -> calculation.calculate(r.id()))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("NO_TAX_TABLE");
        } finally {
            scenarios.update(r.id(), new ScenarioSettings(r.name(), r.employerId(), r.year(), r.yearFollowsCurrent(),
                    r.municipalityId(), r.taxCivilStatus(), r.taxDenomination(), r.taxChildren(),
                    r.taxWealth(), r.safetyMargin(), r.homeofficeDays(), r.holidayWeeks(),
                    r.savingsThreshold(), r.pillar3aYearly(), r.emergencyMonths(), r.emergencyBalance()));
        }
    }

    @Test
    void anIncompleteTableIsNeverUsedAsAnEstimate() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        long id = people.ensureFetchingTable(base.municipalityId(), 2025, "other", "other-household");
        people.addTaxRow(id, BigDecimal.valueOf(65000), BigDecimal.valueOf(1));
        assertThat(people.estimateTable(base.municipalityId(), "other-household")).isEmpty();
    }

    @Test
    void migrationV9RetiresTablesKeyedByGrossSoTheyAreNeverUsed() throws Exception {
        long id = jdbc.sql("""
                insert into tax_table (municipality_id, year, profile_hash, household_hash, status, origin)
                values (:m,2019,'old-gross','old-household','OK','MANUAL') returning id""").param("m", base.municipalityId()).query(Long.class).single();
        try {
            String sql = new String(new org.springframework.core.io.ClassPathResource(
                    "db/migration/V9__tax_tables_keyed_by_net.sql").getInputStream().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8);
            jdbc.sql(sql).update();
            assertThat(jdbc.sql("select status from tax_table where id=:i").param("i", id).query(String.class).single())
                    .isEqualTo("GROSS");
            assertThat(people.estimateTable(base.municipalityId(), "old-household")).isEmpty();
        } finally {
            jdbc.sql("delete from tax_table where id=:i").param("i", id).update();
            // the demo table was retired by the script as well: make it a valid (net keyed) table again
            jdbc.sql("update tax_table set status='OK' where origin in ('MANUAL','DEMO') and status='GROSS'").update();
        }
    }

    // ---- the wealth table ----

    /** The demo has a complete wealth table for 2026; take it away so the fetch has something to do. */
    private void withoutWealthTable() {
        var demo = people.findWealthTable(base.municipalityId(), base.year(), profiles.profile(base).householdHash());
        demo.ifPresent(t -> savedWealthRows = people.wealthRowsOf(t.id()));
        jdbc.sql("delete from wealth_table").update();
    }

    private List<ch.personalbudget.data.Rows.WealthRowEntry> savedWealthRows;

    /** Puts the demo's wealth table back after a test that took it away or fetched another one. */
    @org.junit.jupiter.api.AfterEach
    void restoreTheDemoWealthTable() {
        if (savedWealthRows != null) {
            jdbc.sql("delete from wealth_table").update();
            people.replaceWealthTable(base.municipalityId(), base.year(), profiles.profile(base).householdHash(),
                    savedWealthRows);
            savedWealthRows = null;
        }
    }

    private TaxTable wealthTable() {
        return people.findWealthTable(base.municipalityId(), base.year(), profiles.profile(base).householdHash())
                .map(t -> new TaxTable(t.id(), t.status(), t.lastError())).orElseThrow();
    }

    private record TaxTable(long id, String status, String lastError) {
    }

    private List<TaxRequest> wealthRequests() {
        return estv.requests.stream().filter(r -> r.netIncome1().signum() == 0).toList();
    }

    @Test
    void theWealthTableIsFetchedAtIncomeZeroAndTheHighestWealthComesFirst() {
        withoutWealthTable();
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        service().checkUser(false);

        assertThat(wealthRequests()).extracting(r -> r.wealth().intValue()).containsExactly(60000, 20000, 40000);
        assertThat(wealthRequests()).allMatch(r -> r.netIncome2().signum() == 0);
        // the income table is asked at wealth 0 and the wealth table at income 0
        assertThat(estv.requests.stream().filter(r -> r.netIncome1().signum() > 0))
                .allMatch(r -> r.wealth().signum() == 0);
        assertThat(wealthTable().status()).isEqualTo("OK");
        var rows = people.wealthRowsOf(wealthTable().id());
        assertThat(rows).extracting(r -> r.wealth().intValue()).containsExactly(20000, 40000, 60000);
        assertThat(rows.get(2).tax()).isEqualByComparingTo("600"); // the fake: wealth / 100, not the total tax
    }

    @Test
    void theIncomeTableComesBeforeTheWealthTableOfTheSameBudget() {
        withoutWealthTable();
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        service().checkUser(false);
        int firstWealth = estv.requests.indexOf(wealthRequests().get(0));
        assertThat(estv.requests.subList(0, firstWealth)).hasSize(3).allMatch(r -> r.netIncome1().signum() > 0);
    }

    @Test
    void aWealthTaxOfZeroAtALowWealthIsAValueAndNotAMissingYear() {
        withoutWealthTable();
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        estv.wealthTaxOf = w -> w.intValue() <= 40000 ? BigDecimal.ZERO : BigDecimal.valueOf(5);
        service().checkUser(false);
        assertThat(wealthTable().status()).isEqualTo("OK");
        assertThat(people.wealthRowsOf(wealthTable().id())).extracting(r -> r.tax().intValue())
                .containsExactly(0, 0, 5);
    }

    @Test
    void whenTheHighestWealthAnswersAllZeroTheYearIsNotPublishedAndNothingIsStored() {
        withoutWealthTable();
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        estv.available = false;
        service().checkUser(false);
        assertThat(wealthRequests()).hasSize(1); // only the highest wealth was asked
        assertThat(wealthTable().status()).isEqualTo("FETCHING");
        assertThat(wealthTable().lastError()).isEqualTo(TaxFetchService.YEAR_NOT_AVAILABLE);
        assertThat(people.wealthRowsOf(wealthTable().id())).isEmpty();
    }

    @Test
    void anInterruptedWealthFetchContinuesWithTheMissingSteps() {
        withoutWealthTable();
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        long id = people.ensureWealthTable(base.municipalityId(), base.year(), profiles.profile(base).householdHash());
        people.addWealthRow(id, BigDecimal.valueOf(60000), BigDecimal.valueOf(600));
        service().checkUser(false);
        assertThat(wealthRequests()).extracting(r -> r.wealth().intValue()).containsExactly(20000, 40000);
        assertThat(wealthTable().status()).isEqualTo("OK");
    }

    @Test
    void theWealthTaxIsAddedToTheIncomeTaxOfTheBudget() {
        var ledger = new ch.personalbudget.data.LedgerRepo(jdbc);
        BigDecimal before = calculation.calculate(base.id()).result().taxYearly();
        ledger.insert("Sparkonto", "OPENING", LocalDate.of(2025, 12, 31), BigDecimal.valueOf(100000), null, false);
        var calc = calculation.calculate(base.id());
        // the demo wealth table has 98 at 100'000
        assertThat(calc.result().taxYearly()).isEqualByComparingTo(before.add(BigDecimal.valueOf(98)));
        assertThat(calc.wealthTaxYearly()).isEqualByComparingTo(BigDecimal.valueOf(98)); // the part of the tax for the hover card
        assertThat(calc.warnings()).noneMatch(w -> w.startsWith("WEALTH_TAX"));
    }

    @Test
    void aWealthAboveTheTableIsCalculatedAndSaysSo() {
        var ledger = new ch.personalbudget.data.LedgerRepo(jdbc);
        BigDecimal before = calculation.calculate(base.id()).result().taxYearly();
        ledger.insert("Sparkonto", "OPENING", LocalDate.of(2025, 12, 31), BigDecimal.valueOf(700000), null, false);
        var calc = calculation.calculate(base.id());
        // demo table: 2053 at 600'000 after 1975 at 580'000, so 78 per step; 700'000 is five steps further
        assertThat(calc.result().taxYearly()).isEqualByComparingTo(before.add(BigDecimal.valueOf(2053 + 5 * 78)));
        assertThat(calc.warnings()).contains("WEALTH_TAX_CALCULATED:600000");
    }

    @Test
    void withoutAWealthTableTheIncomeTaxAloneIsUsedWithAWarning() {
        withoutWealthTable();
        var ledger = new ch.personalbudget.data.LedgerRepo(jdbc);
        BigDecimal before = calculation.calculate(base.id()).result().taxYearly();
        ledger.insert("Sparkonto", "OPENING", LocalDate.of(2025, 12, 31), BigDecimal.valueOf(100000), null, false);
        var calc = calculation.calculate(base.id());
        assertThat(calc.result().taxYearly()).isEqualByComparingTo(before);
        assertThat(calc.warnings()).contains("WEALTH_TAX_MISSING");
    }

    @Test
    void noWealthNeedsNoWealthTableAndNoWarning() {
        withoutWealthTable();
        assertThat(calculation.calculate(base.id()).warnings()).noneMatch(w -> w.startsWith("WEALTH_TAX"));
    }

    @Test
    void theProjectionPaysTheWealthTaxOfTheYearWithLessSavings() {
        var first = java.time.YearMonth.of(2026, 12);
        var none = calculation.project(base.id(), first, 1);
        new ch.personalbudget.data.LedgerRepo(jdbc).insert("Sparkonto", "OPENING", LocalDate.of(2025, 12, 31),
                BigDecimal.valueOf(100000), null, false);
        var rich = calculation.project(base.id(), first, 1);
        BigDecimal saved0 = total(none.steps().get(0)).subtract(total(none.start()));
        BigDecimal saved1 = total(rich.steps().get(0)).subtract(total(rich.start()));
        // 98 a year is 8.17 a month, rounded up to the Rappen step in the budget
        assertThat(saved0.subtract(saved1)).isBetween(BigDecimal.valueOf(8), BigDecimal.valueOf(8.5));
    }

    @Test
    void theProjectionSaysWhenItCalculatedAWealthTaxAboveTheTable() {
        new ch.personalbudget.data.LedgerRepo(jdbc).insert("Sparkonto", "OPENING", LocalDate.of(2025, 12, 31),
                BigDecimal.valueOf(700000), null, false);
        var p = calculation.project(base.id(), java.time.YearMonth.of(2026, 12), 14);
        assertThat(p.warnings()).containsExactly("WEALTH_TAX_CALCULATED:600000:2026-12");
    }

    @Test
    void theProjectionTakesTheWealthOfTheEndOfTheYearForTheNextYear() {
        // no wealth at the end of 2025: 2026 pays none; the projection saves during 2026 and the wealth at the
        // end of December decides the tax of 2027, which the projection pays in January 2027
        var ledger = new ch.personalbudget.data.LedgerRepo(jdbc);
        ledger.insert("Sparkonto", "OPENING", LocalDate.of(2026, 1, 1), BigDecimal.valueOf(100000), null, false);
        var p = calculation.project(base.id(), java.time.YearMonth.of(2026, 11), 4); // Nov, Dec, Jan, Feb
        BigDecimal december = total(p.steps().get(1)).subtract(total(p.steps().get(0)));
        BigDecimal january = total(p.steps().get(2)).subtract(total(p.steps().get(1)));
        // the wealth tax of 2027 (about 98 or more) lowers what is saved in January, 2026 had none
        assertThat(january).isLessThan(december);
    }

    private static BigDecimal total(java.util.Map<String, BigDecimal> balances) {
        return balances.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    // ---- the request limit and the queue ----

    @Test
    void theLimitPerHourMakesTheFetchWaitAnHourAndEveryRequestIsWrittenDown() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        service(estv, 3).checkUser(false);
        // 1 location search + 3 calculations; the clock does not move, so the 4th and the later ones wait
        assertThat(sleeps).contains(Duration.ofHours(1));
        assertThat(people.estvRequestsSince(clock.instant().minus(Duration.ofHours(1)))).hasSize(4);
    }

    @Test
    void theRequestsOfAnEarlierRunCountAfterARestart() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        for (int i = 0; i < 3; i++) {
            people.recordEstvRequest(clock.instant().minus(Duration.ofMinutes(50 - i)));
        }
        service(estv, 3).checkUser(false);
        // the three requests of the last hour used the limit up: the first new request waits for the oldest to age
        assertThat(sleeps).contains(Duration.ofMinutes(10));
    }

    @Test
    void theQueueListsTheMissingTablesInOrderWithEstimates() {
        withoutWealthTable();
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        var queue = service().queue();
        String income = TaxFetchService.key(TaxFetchService.Kind.INCOME, base.municipalityId(), base.year(),
                profiles.profile(base).hash());
        String wealthKey = TaxFetchService.key(TaxFetchService.Kind.WEALTH, base.municipalityId(), base.year(),
                profiles.profile(base).householdHash());
        assertThat(queue.keySet()).containsExactly(income, wealthKey);
        var first = queue.get(income);
        var second = queue.get(wealthKey);
        assertThat(first.position()).isEqualTo(1);
        assertThat(second.position()).isEqualTo(2);
        assertThat(first.length()).isEqualTo(2);
        // location search + 3 steps, 6 seconds each (5 s pause + about 1 s for the request)
        assertThat(first.startsInSeconds()).isZero();
        assertThat(first.doneInSeconds()).isEqualTo(24);
        assertThat(second.startsInSeconds()).isEqualTo(24);
        assertThat(second.doneInSeconds()).isEqualTo(24 + 18);
    }

    @Test
    void aTableThatIsCompleteOrWaitsForTheBirthdayIsNotInTheQueue() {
        assertThat(service().queue()).isEmpty(); // no birthday, demo tables complete or waiting
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        service().checkUser(false);
        assertThat(service().queue()).isEmpty();
    }

    // ---- more of the queue, the pauses and the failures of the wealth table ----

    private long otherScenario(String name, int year, int children) {
        return scenarios.insert(false, new ScenarioSettings(name, base.employerId(), year, false, base.municipalityId(),
                base.taxCivilStatus(), base.taxDenomination(), children, base.taxWealth(), base.safetyMargin(),
                base.homeofficeDays(), base.holidayWeeks(), base.savingsThreshold(), base.pillar3aYearly(),
                base.emergencyMonths(), base.emergencyBalance()));
    }

    @Test
    void theBudgetInUseComesFirstThenTheCurrentYearThenLaterOnes() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        long later = otherScenario("Spaeter (Test)", 2027, 0);
        long kids = otherScenario("Kinder (Test)", 2026, 1);
        try {
            var jobs = service().jobs();
            // Monatsbudget 2026: income, wealth; Kinder 2026: income, wealth (new household); Später 2027: income, wealth
            assertThat(jobs).extracting(j -> j.kind() + " " + j.need().scenario().name())
                    .containsExactly("INCOME Monatsbudget", "WEALTH Monatsbudget", "INCOME Kinder (Test)",
                            "WEALTH Kinder (Test)", "INCOME Spaeter (Test)", "WEALTH Spaeter (Test)");
            var queue = service().queue();
            assertThat(queue.values()).extracting(TaxFetchService.QueueInfo::position).startsWith(1, 2);
            // the demo's wealth table of the Monatsbudget is complete, so it is not waiting
            assertThat(queue).hasSize(5);
        } finally {
            scenarios.delete(later);
            scenarios.delete(kids);
        }
    }

    @Test
    void twoScenariosOfOneHouseholdAndYearShareOneWealthTable() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        long same = otherScenario("Gleich (Test)", 2026, 0);
        try {
            assertThat(service().jobs().stream().filter(j -> j.kind() == TaxFetchService.Kind.WEALTH)).hasSize(1);
        } finally {
            scenarios.delete(same);
        }
    }

    @Test
    void withoutBirthdayTheWealthTableWaitsAndCostsNoRequest() {
        withoutWealthTable();
        service().checkUser(false);
        assertThat(estv.requests).isEmpty();
        assertThat(estv.searches).isEmpty();
        assertThat(wealthTable().lastError()).isEqualTo(TaxFetchService.NO_BIRTHDAY);
        assertThat(service().queue()).isEmpty(); // not in the queue until the birthday is there
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        service().checkUser(false);
        assertThat(wealthTable().status()).isEqualTo("OK");
    }

    @Test
    void anUnknownLocationStopsTheWealthTableToo() {
        withoutWealthTable();
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        estv.locations = List.of();
        service().checkUser(false);
        assertThat(wealthTable().status()).isEqualTo("FETCHING");
        assertThat(wealthTable().lastError()).isEqualTo(TaxFetchService.LOCATION_NOT_FOUND);
        assertThat(estv.requests).isEmpty();
    }

    @Test
    void threeFailuresInARowStopTheWealthTableAndAForcedRetryContinues() {
        withoutWealthTable();
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        FakeEstv failing = new FakeEstv() {
            @Override
            public TaxResult calculate(TaxRequest request) throws EstvException {
                // the income table is fine; the wealth requests fail until the flag is lifted
                if (request.netIncome1().signum() == 0 && broken) {
                    throw new EstvException("boom");
                }
                return super.calculate(request);
            }
        };
        broken = true;
        service(failing).checkUser(false);
        assertThat(wealthTable().status()).isEqualTo("FETCHING");
        assertThat(wealthTable().lastError()).isEqualTo(TaxFetchService.ESTV_ERROR);
        assertThat(people.wealthRowsOf(wealthTable().id())).isEmpty();
        broken = false;
        service(failing).checkUser(false);                 // too early for an automatic retry
        assertThat(wealthTable().status()).isEqualTo("FETCHING");
        service(failing).checkUser(true);
        assertThat(wealthTable().status()).isEqualTo("OK");
    }

    private boolean broken;

    @Test
    void afterTooManyRequestsEverythingIsPausedUntilTheRetryTime() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        for (int i = 0; i < 5; i++) {
            estv.failures.add(new TooManyRequests("429", 0));
        }
        var svc = service();
        svc.checkUser(false);
        var pause = svc.pause().orElseThrow();
        assertThat(pause.reason()).isEqualTo(TaxFetchService.TOO_MANY_REQUESTS);
        assertThat(pause.until()).isEqualTo(clock.instant().plus(Duration.ofHours(6)));
        clock.now = clock.now.plus(Duration.ofHours(7));
        assertThat(svc.pause()).isEmpty();
        clock.now = Instant.parse("2026-12-03T10:00:00Z");
    }

    @Test
    void whileWaitingForTheLimitPerHourThePauseIsReportedAndThenGone() {
        settings.setBirthday(LocalDate.of(1999, 5, 5));
        TaxFetchService[] holder = new TaxFetchService[1];
        List<Object> seen = new ArrayList<>();
        holder[0] = new TaxFetchService(estv, people, scenarios, profiles, clock, new RequestBudget(people, clock, 2),
                true, THREE_STEPS, WEALTH_STEPS, new FetchThrottle(Duration.ofSeconds(5), Duration.ofMinutes(5), 10),
                d -> {
                    if (d.equals(Duration.ofHours(1))) {
                        seen.add(holder[0].pause().orElse(null));
                    }
                }, Duration.ofHours(6), Duration.ofDays(14));
        holder[0].checkUser(false);
        assertThat(seen).isNotEmpty().doesNotContainNull();
        var pause = (TaxFetchService.Pause) seen.get(0);
        assertThat(pause.reason()).isEqualTo("BUDGET");
        assertThat(pause.until()).isAfter(clock.instant());
        assertThat(holder[0].pause()).isEmpty();
    }

    @Test
    void theJanuaryTaxOfTheNextYearComesFromTheWealthAtTheEndOfDecember() {
        // nothing at the end of 2025, so 2026 pays no wealth tax; about 105'000 are saved by December 2026, which
        // is the next higher step 120'000 of the demo table: 176 more tax a year, 14.70 more a month
        new ch.personalbudget.data.LedgerRepo(jdbc).insert("Sparkonto", "OPENING", LocalDate.of(2026, 1, 1),
                BigDecimal.valueOf(100000), null, false);
        var p = calculation.project(base.id(), java.time.YearMonth.of(2026, 11), 4); // Nov, Dec, Jan, Feb
        BigDecimal december = total(p.steps().get(1)).subtract(total(p.steps().get(0)));
        BigDecimal january = total(p.steps().get(2)).subtract(total(p.steps().get(1)));
        BigDecimal february = total(p.steps().get(3)).subtract(total(p.steps().get(2)));
        assertThat(december.subtract(january)).isBetween(BigDecimal.valueOf(14), BigDecimal.valueOf(15.5));
        assertThat(february).isCloseTo(january, org.assertj.core.data.Offset.offset(BigDecimal.valueOf(0.5)));
    }

    // ---- the request ----

    @Test
    void marriedPeopleSendThePartnerAndTheChildren() {
        TaxProfile p = new TaxProfile("VERHEIRATET", "REFORMIERT", 2, 35);
        TaxRequest r = service().request("5", 2026, p, BigDecimal.valueOf(100000), BigDecimal.valueOf(10000));
        assertThat(r.relationship()).isEqualTo(2);
        assertThat(r.confession1()).isEqualTo(1);
        assertThat(r.confession2()).isEqualTo(1);
        assertThat(r.childAges()).hasSize(2);
        assertThat(r.netIncome1()).isEqualByComparingTo("100000");
        assertThat(r.netIncome2()).isEqualByComparingTo("0");
        assertThat(r.wealth()).isEqualByComparingTo("10000");
    }

    // ---- wealth ----

    @Test
    void wealthIsTheLedgerOnThe31stOfDecemberWithoutThePillar3a() {
        // "Säule 3a" is a primary position of the demo's base budget: primary money never counts as wealth
        var ledger = new ch.personalbudget.data.LedgerRepo(jdbc);
        ledger.insert("Notfallkonto", "OPENING", LocalDate.of(2025, 12, 31), BigDecimal.valueOf(10000), null, false);
        ledger.insert("Anlage Fonds", "OPENING", LocalDate.of(2025, 12, 31), BigDecimal.valueOf(20000), null, false);
        ledger.insert("Sparkonto", "OPENING", LocalDate.of(2025, 12, 31), BigDecimal.valueOf(3000), null, false);
        ledger.insert("Säule 3a", "OPENING", LocalDate.of(2025, 12, 31), BigDecimal.valueOf(5000), null, false);
        ledger.insert("Sparkonto", "MONTHLY", LocalDate.of(2026, 1, 31), BigDecimal.valueOf(999), null, false);

        var w = wealth.wealth(2026, BigDecimal.valueOf(777));
        assertThat(w.amount()).isEqualByComparingTo("33000");
        assertThat(w.source()).isEqualTo(WealthService.Source.LEDGER);

        // only for that year
        assertThat(wealth.wealth(2027, null).amount()).isEqualByComparingTo("33999"); // 31 Dec 2026 incl. +999
    }

    @Test
    void withoutLedgerValuesTheManualWealthIsUsed() {
        var w = wealth.wealth(2026, BigDecimal.valueOf(5000));
        assertThat(w.amount()).isEqualByComparingTo("5000");
        assertThat(w.source()).isEqualTo(WealthService.Source.MANUAL);
        assertThat(wealth.wealth(2026, null).amount()).isEqualByComparingTo("0");
    }
}
