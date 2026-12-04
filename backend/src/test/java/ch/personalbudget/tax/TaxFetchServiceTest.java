package ch.personalbudget.tax;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.ScenarioSettings;
import ch.personalbudget.data.Rows.TaxTableRow;
import ch.personalbudget.data.ScenarioRepo;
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
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    PeopleRepo people;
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
                    available);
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
    private long userId;
    private ScenarioRow base;

    private TaxFetchService service() {
        return new TaxFetchService(estv, people, scenarios, profiles, clock, true, THREE_STEPS,
                new FetchThrottle(Duration.ofSeconds(5), Duration.ofMinutes(5), 10), sleeps::add,
                Duration.ofHours(6), Duration.ofDays(14));
    }

    @BeforeEach
    void reset() {
        userId = people.findUser("demo").orElseThrow().id();
        jdbc.sql("delete from tax_table where user_id=:u and origin='AUTO'").param("u", userId).update();
        jdbc.sql("update municipality set estv_id=null where user_id=:u").param("u", userId).update();
        jdbc.sql("delete from investment_override where user_id=:u").param("u", userId).update();
        people.setBirthday(userId, null);
        base = scenarios.findBase(userId).orElseThrow();
    }

    private TaxTableRow table() {
        TaxProfile p = profiles.profile(scenarios.findBase(userId).orElseThrow());
        return people.findTaxTable(userId, base.municipalityId(), base.year(), p.hash()).orElseThrow();
    }

    // ---- the fetch ----

    @Test
    void fetchesOneTaxPerNetIncomeStep() {
        people.setBirthday(userId, LocalDate.of(1999, 5, 5));
        service().checkUser(userId, false);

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
        assertThat(calculation.calculate(userId, base.id()).warnings()).noneMatch(w -> w.startsWith("TAX_ESTIMATED"));
    }

    @Test
    void theLocationIsLookedUpOnceAndSaved() {
        people.setBirthday(userId, LocalDate.of(1999, 5, 5));
        service().checkUser(userId, false);
        assertThat(estv.searches).containsExactly("Mels");
        assertThat(people.findMunicipality(userId, base.municipalityId()).orElseThrow().estvId())
                .isEqualTo("888700000");
        assertThat(estv.requests).allMatch(r -> r.locationId().equals("888700000"));
    }

    @Test
    void pausesBetweenRequestsButNotBeforeTheFirst() {
        people.setBirthday(userId, LocalDate.of(1999, 5, 5));
        service().checkUser(userId, false);
        // 1 location search + 3 tax requests = 4 requests, 3 pauses of 5 seconds
        assertThat(sleeps).containsExactly(Duration.ofSeconds(5), Duration.ofSeconds(5), Duration.ofSeconds(5));
    }

    @Test
    void withoutBirthdayNothingIsSentAndTheTableWaits() {
        // a wealth override makes the profile differ from the complete demo table (which has no birthday either)
        people.setInvestmentOverride(userId, 2026, BigDecimal.valueOf(5000));
        service().checkUser(userId, false);
        assertThat(estv.requests).isEmpty();
        assertThat(estv.searches).isEmpty();
        assertThat(table().status()).isEqualTo("FETCHING");
        assertThat(table().lastError()).isEqualTo(TaxFetchService.NO_BIRTHDAY);
        // a missing birthday costs no request, so the next check tries again at once
        people.setBirthday(userId, LocalDate.of(1999, 5, 5));
        service().checkUser(userId, false);
        assertThat(table().status()).isEqualTo("OK");
    }

    @Test
    void anIncompleteTableIsNotUsedAndTheJobContinuesWhereItStopped() {
        people.setBirthday(userId, LocalDate.of(1999, 5, 5));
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
        new TaxFetchService(failing, people, scenarios, profiles, clock, true, THREE_STEPS,
                new FetchThrottle(Duration.ofSeconds(5), Duration.ofMinutes(5), 10), sleeps::add,
                Duration.ofHours(6), Duration.ofDays(14)).checkUser(userId, false);

        assertThat(table().status()).isEqualTo("FETCHING");
        assertThat(table().failures()).isEqualTo(1);
        assertThat(table().lastError()).isEqualTo(TaxFetchService.ESTV_ERROR);
        assertThat(people.taxRowsOf(table().id())).hasSize(2);
        // not offered while incomplete: no exact table, and the calculation uses the estimate
        assertThat(calculation.calculate(userId, base.id()).warnings()).contains("TAX_ESTIMATED:2026");

        // too early for an automatic retry, a forced retry continues with the missing step only
        service().checkUser(userId, false);
        assertThat(estv.requests).isEmpty();
        service().checkUser(userId, true);
        assertThat(estv.requests).extracting(r -> r.netIncome1().intValue()).hasSize(1);
        assertThat(table().status()).isEqualTo("OK");
        assertThat(people.taxRowsOf(table().id())).hasSize(3);
    }

    @Test
    void tooManyRequestsSlowsDownAndHonoursRetryAfter() {
        people.setBirthday(userId, LocalDate.of(1999, 5, 5));
        estv.failures.add(new TooManyRequests("429", 30));
        service().checkUser(userId, false);
        assertThat(table().status()).isEqualTo("OK");
        // search, then the first calculation fails: the next pause is the longer of 2 x 5 s and Retry-After 30 s
        assertThat(sleeps).contains(Duration.ofSeconds(30));
    }

    @Test
    void stopsAfterThreeFailuresInARowAndRetriesLater() {
        people.setBirthday(userId, LocalDate.of(1999, 5, 5));
        for (int i = 0; i < 5; i++) {
            estv.failures.add(new TooManyRequests("429", 0));
        }
        service().checkUser(userId, false);
        assertThat(table().status()).isEqualTo("FETCHING");
        assertThat(table().lastError()).isEqualTo(TaxFetchService.TOO_MANY_REQUESTS);
        assertThat(table().failures()).isEqualTo(1);
        assertThat(estv.requests).isEmpty();
        assertThat(estv.failures).hasSize(2); // exactly 3 attempts were made
        // the delay doubled on every refusal: 5 -> 10 -> 20 -> 40
        assertThat(sleeps).containsExactly(Duration.ofSeconds(5), Duration.ofSeconds(10), Duration.ofSeconds(20));

        // before the retry time nothing happens, afterwards the job tries again
        estv.failures.clear();
        service().checkUser(userId, false);
        assertThat(estv.requests).isEmpty();
        clock.now = clock.now.plus(Duration.ofHours(7));
        service().checkUser(userId, false);
        assertThat(table().status()).isEqualTo("OK");
    }

    @Test
    void aYearThatIsNotPublishedYetStoresNothingAndIsRetriedAboutTwiceAMonth() {
        people.setBirthday(userId, LocalDate.of(1999, 5, 5));
        estv.available = false;
        service().checkUser(userId, false);
        assertThat(table().status()).isEqualTo("FETCHING");
        assertThat(table().lastError()).isEqualTo(TaxFetchService.YEAR_NOT_AVAILABLE);
        assertThat(people.taxRowsOf(table().id())).isEmpty();
        assertThat(table().failures()).isZero(); // not a failure of ours

        int before = estv.requests.size();
        clock.now = clock.now.plus(Duration.ofDays(13));
        service().checkUser(userId, false);
        assertThat(estv.requests).hasSize(before); // still waiting

        clock.now = clock.now.plus(Duration.ofDays(2));
        estv.available = true;
        service().checkUser(userId, false);
        assertThat(table().status()).isEqualTo("OK"); // the check ends by itself once the table exists
        int after = estv.requests.size();
        service().checkUser(userId, false);
        assertThat(estv.requests).hasSize(after);
    }

    @Test
    void anUnclearLocationIsReportedAndNothingIsFetched() {
        people.setBirthday(userId, LocalDate.of(1999, 5, 5));
        estv.locations = List.of();
        service().checkUser(userId, false);
        assertThat(table().lastError()).isEqualTo(TaxFetchService.LOCATION_NOT_FOUND);

        estv.locations = List.of(new Location("1", "Mels", "SG", "8887"), new Location("2", "Mels", "SG", "8888"));
        service().checkUser(userId, true);
        assertThat(table().lastError()).isEqualTo(TaxFetchService.LOCATION_AMBIGUOUS);
        assertThat(estv.requests).isEmpty();
    }

    @Test
    void theCantonAndTheExactNameNarrowDownTheLocation() {
        people.setBirthday(userId, LocalDate.of(1999, 5, 5));
        estv.locations = List.of(new Location("1", "Mels", "SG", "8887"), new Location("2", "Mels", "BE", "3000"),
                new Location("3", "Melsbach", "SG", "9999"));
        service().checkUser(userId, false);
        assertThat(table().status()).isEqualTo("OK");
        assertThat(estv.requests).allMatch(r -> r.locationId().equals("1"));
    }

    // ---- the estimate ----

    @Test
    void whileTheExactTableIsMissingTheLatestCompleteOneOfTheSameHouseholdIsUsedAndMarked() {
        // the demo table (2026) is complete; a birthday changes the profile, so the exact table is missing
        people.setBirthday(userId, LocalDate.of(1999, 5, 5));
        var calc = calculation.calculate(userId, base.id());
        assertThat(calc.warnings()).contains("TAX_ESTIMATED:2026");
        assertThat(calc.result().taxYearly()).isEqualByComparingTo("7020"); // the demo table's tax on the net 64217.40
    }

    @Test
    void aDifferentHouseholdGetsNoEstimate() {
        people.setBirthday(userId, LocalDate.of(1999, 5, 5));
        ScenarioRow r = base;
        scenarios.update(userId, r.id(), new ScenarioSettings(r.name(), r.employerId(), r.year(), r.municipalityId(),
                r.taxCivilStatus(), r.taxDenomination(), 2, r.taxPartnerIncome(), r.taxWealth(), r.safetyMargin(),
                r.homeofficeDays(), r.holidayWeeks(), r.savingsThreshold(), r.pillar3aYearly(), r.emergencyMonths(),
                r.emergencyBalance()));
        try {
            assertThatThrownBy(() -> calculation.calculate(userId, r.id()))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("NO_TAX_TABLE");
        } finally {
            scenarios.update(userId, r.id(), new ScenarioSettings(r.name(), r.employerId(), r.year(),
                    r.municipalityId(), r.taxCivilStatus(), r.taxDenomination(), r.taxChildren(),
                    r.taxPartnerIncome(), r.taxWealth(), r.safetyMargin(), r.homeofficeDays(), r.holidayWeeks(),
                    r.savingsThreshold(), r.pillar3aYearly(), r.emergencyMonths(), r.emergencyBalance()));
        }
    }

    @Test
    void anIncompleteTableIsNeverUsedAsAnEstimate() {
        people.setBirthday(userId, LocalDate.of(1999, 5, 5));
        long id = people.ensureFetchingTable(userId, base.municipalityId(), 2025, "other", "other-household");
        people.addTaxRow(id, BigDecimal.valueOf(65000), BigDecimal.valueOf(1));
        assertThat(people.estimateTable(userId, base.municipalityId(), "other-household")).isEmpty();
    }

    // ---- tables saved before the automatic fetch existed ----

    @Test
    void migrationV8GivesOldTablesTheirHouseholdSoTheyCanServeAsEstimate() throws Exception {
        // an old-style table: profile hash = sha256(civil|denomination|children|partner|wealth), no household hash
        String oldHash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest("LEDIG|KONFESSIONSLOS|0||".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        long id = jdbc.sql("""
                insert into tax_table (user_id, municipality_id, year, profile_hash, status, origin)
                values (:u,:m,2020,:h,'OK','MANUAL') returning id""")
                .param("u", userId).param("m", base.municipalityId()).param("h", oldHash).query(Long.class).single();
        try {
            assertThat(base.taxWealth()).isNull();
            assertThat(base.taxPartnerIncome()).isNull();
            String sql = new String(new org.springframework.core.io.ClassPathResource(
                    "db/migration/V8__backfill_household_hash.sql").getInputStream().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8);
            jdbc.sql(sql).update();
            TaxProfile p = profiles.profile(base);
            var row = jdbc.sql("select household_hash from tax_table where id=:i").param("i", id)
                    .query(String.class).single();
            assertThat(row).isEqualTo(p.householdHash());
        } finally {
            jdbc.sql("delete from tax_table where id=:i").param("i", id).update();
        }
    }

    @Test
    void migrationV9RetiresTablesKeyedByGrossSoTheyAreNeverUsed() throws Exception {
        long id = jdbc.sql("""
                insert into tax_table (user_id, municipality_id, year, profile_hash, household_hash, status, origin)
                values (:u,:m,2019,'old-gross','old-household','OK','MANUAL') returning id""")
                .param("u", userId).param("m", base.municipalityId()).query(Long.class).single();
        try {
            String sql = new String(new org.springframework.core.io.ClassPathResource(
                    "db/migration/V9__tax_tables_keyed_by_net.sql").getInputStream().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8);
            jdbc.sql(sql).update();
            assertThat(jdbc.sql("select status from tax_table where id=:i").param("i", id).query(String.class).single())
                    .isEqualTo("GROSS");
            assertThat(people.estimateTable(userId, base.municipalityId(), "old-household")).isEmpty();
        } finally {
            jdbc.sql("delete from tax_table where id=:i").param("i", id).update();
            // the demo table was retired by the script as well: make it a valid (net keyed) table again
            jdbc.sql("update tax_table set status='OK' where user_id=:u and origin='MANUAL' and status='GROSS'")
                    .param("u", userId).update();
        }
    }

    // ---- the request ----

    @Test
    void marriedPeopleSendThePartnerAndTheChildren() {
        TaxProfile p = new TaxProfile("VERHEIRATET", "REFORMIERT", 2, BigDecimal.valueOf(40000),
                BigDecimal.valueOf(10000), 35);
        TaxRequest r = service().request("5", 2026, p, BigDecimal.valueOf(100000));
        assertThat(r.relationship()).isEqualTo(2);
        assertThat(r.confession1()).isEqualTo(1);
        assertThat(r.confession2()).isEqualTo(1);
        assertThat(r.childAges()).hasSize(2);
        assertThat(r.netIncome1()).isEqualByComparingTo("100000");
        assertThat(r.netIncome2()).isEqualByComparingTo("40000");
        assertThat(r.wealth()).isEqualByComparingTo("10000");
    }

    // ---- wealth ----

    @Test
    void wealthIsTheLedgerOnThe31stOfDecemberWithoutThePillar3a() {
        long u = people.insertUser("wealth-user", "x");
        // Säule 3a is a primary position of the base budget: primary money never counts as wealth
        long sc = scenarios.insert(u, true, new ch.personalbudget.data.Rows.ScenarioSettings("Monatsbudget", null, 2026,
                null, "LEDIG", "KONFESSIONSLOS", 0, null, null, new BigDecimal("0.03"), BigDecimal.TWO,
                BigDecimal.valueOf(5), new BigDecimal("0.2"), BigDecimal.ZERO, 6, BigDecimal.ZERO));
        scenarios.insertTarget(sc, new ch.personalbudget.data.Rows.TargetRow(0, sc, "Säule 3a", BigDecimal.ZERO, false, -1,
                null, "PRIMARY", BigDecimal.valueOf(105), 12, null, null, null), -1);
        var ledger = new ch.personalbudget.data.LedgerRepo(jdbc);
        ledger.insert(u, "Notfallkonto", "OPENING", LocalDate.of(2025, 12, 31), BigDecimal.valueOf(10000), null, false);
        ledger.insert(u, "Anlage Fonds", "OPENING", LocalDate.of(2025, 12, 31), BigDecimal.valueOf(20000), null, false);
        ledger.insert(u, "Sparkonto", "OPENING", LocalDate.of(2025, 12, 31), BigDecimal.valueOf(3000), null, false);
        ledger.insert(u, "Säule 3a", "OPENING", LocalDate.of(2025, 12, 31), BigDecimal.valueOf(5000), null, false);
        ledger.insert(u, "Sparkonto", "MONTHLY", LocalDate.of(2026, 1, 31), BigDecimal.valueOf(999), null, false);

        var w = wealth.wealth(u, 2026, BigDecimal.valueOf(777));
        assertThat(w.amount()).isEqualByComparingTo("33000");
        assertThat(w.source()).isEqualTo(WealthService.Source.LEDGER);

        // the investment fund can be overridden for the year
        people.setInvestmentOverride(u, 2026, BigDecimal.valueOf(25000));
        var o = wealth.wealth(u, 2026, null);
        assertThat(o.amount()).isEqualByComparingTo("38000");
        assertThat(o.source()).isEqualTo(WealthService.Source.OVERRIDE);
        // only for that year
        assertThat(wealth.wealth(u, 2027, null).amount()).isEqualByComparingTo("33999"); // 31 Dec 2026 incl. +999
    }

    @Test
    void withoutLedgerValuesTheManualWealthIsUsed() {
        long u = people.insertUser("wealth-user-2", "x");
        var w = wealth.wealth(u, 2026, BigDecimal.valueOf(5000));
        assertThat(w.amount()).isEqualByComparingTo("5000");
        assertThat(w.source()).isEqualTo(WealthService.Source.MANUAL);
        assertThat(wealth.wealth(u, 2026, null).amount()).isEqualByComparingTo("0");
    }

    @Test
    void theOverrideAloneIsEnoughWhenTheLedgerIsEmpty() {
        long u = people.insertUser("wealth-user-3", "x");
        people.setInvestmentOverride(u, 2026, BigDecimal.valueOf(12000));
        assertThat(wealth.wealth(u, 2026, BigDecimal.valueOf(5000)).amount()).isEqualByComparingTo("12000");
    }
}
