package ch.personalbudget.tax;

import ch.personalbudget.calc.BudgetCalculator;
import ch.personalbudget.tax.EstvClient.EstvException;
import ch.personalbudget.tax.EstvClient.TaxRequest;
import ch.personalbudget.tax.EstvClient.TooManyRequests;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static ch.personalbudget.calc.Money.bd;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Rules that need no database: throttle, steps, profile hash, net derivation, age, wealth rounding, HTTP client. */
class TaxUnitTest {

    // ---- throttle ----

    @Test
    void throttleStartsAtTheBaseDelayAndDoublesOnTooManyRequests() {
        var t = new FetchThrottle(Duration.ofSeconds(5), Duration.ofMinutes(5), 10);
        assertThat(t.delay()).isEqualTo(Duration.ofSeconds(5));
        t.tooManyRequests(Duration.ZERO);
        assertThat(t.delay()).isEqualTo(Duration.ofSeconds(10));
        t.tooManyRequests(Duration.ZERO);
        assertThat(t.delay()).isEqualTo(Duration.ofSeconds(20));
    }

    @Test
    void throttleHonoursRetryAfterButNeverExceedsTheCap() {
        var t = new FetchThrottle(Duration.ofSeconds(5), Duration.ofMinutes(5), 10);
        t.tooManyRequests(Duration.ofSeconds(60));
        assertThat(t.delay()).isEqualTo(Duration.ofSeconds(60));
        t.tooManyRequests(Duration.ofHours(1));
        assertThat(t.delay()).isEqualTo(Duration.ofMinutes(5));
        t.tooManyRequests(Duration.ZERO);
        assertThat(t.delay()).isEqualTo(Duration.ofMinutes(5));
    }

    @Test
    void throttleGoesBackToTheBaseDelayAfterEnoughGoodRequests() {
        var t = new FetchThrottle(Duration.ofSeconds(5), Duration.ofMinutes(5), 3);
        t.tooManyRequests(Duration.ZERO);
        t.success();
        t.success();
        assertThat(t.delay()).isEqualTo(Duration.ofSeconds(10));
        t.success();
        assertThat(t.delay()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void aRefusalRestartsTheCountOfGoodRequests() {
        var t = new FetchThrottle(Duration.ofSeconds(5), Duration.ofMinutes(5), 3);
        t.tooManyRequests(Duration.ZERO);
        t.success();
        t.success();
        t.tooManyRequests(Duration.ZERO);
        t.success();
        t.success();
        assertThat(t.delay()).isEqualTo(Duration.ofSeconds(20));
    }

    // ---- steps ----

    @Test
    void theDefaultRangeHas31StepsFrom65000To140000() {
        List<BigDecimal> steps = TaxFetchService.steps(65000, 140000, 2500);
        assertThat(steps).hasSize(31);
        assertThat(steps.get(0)).isEqualByComparingTo("65000");
        assertThat(steps.get(30)).isEqualByComparingTo("140000");
        assertThat(steps.get(1)).isEqualByComparingTo("67500");
    }

    @Test
    void anInvalidRangeIsRefused() {
        assertThatThrownBy(() -> TaxFetchService.steps(100, 50, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TaxFetchService.steps(1, 50, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- net derivation ----

    @Test
    void netYearlyUsesTheSameDeductionsAsTheBudget() {
        // demo: gross 6000/month, AHV 318.00, ALV 66.00, NBU 14.55, PK 250 -> net 5351.45 (see BudgetCalculatorTest)
        BigDecimal net = BudgetCalculator.netYearly(bd(72000), bd("0.053"), bd("0.011"), bd("0.002425"), bd(250));
        assertThat(net).isEqualByComparingTo("64217.40"); // 5351.45 x 12
    }

    @Test
    void netYearlyRoundsEveryDeductionToFiveRappen() {
        // 65000 / 12 = 5416.6667: AHV 287.0833 -> 287.10, ALV 59.5833 -> 59.60, NBU 13.1354 -> 13.15
        BigDecimal net = BudgetCalculator.netYearly(bd(65000), bd("0.053"), bd("0.011"), bd("0.002425"), bd(250));
        assertThat(net.setScale(2, java.math.RoundingMode.HALF_UP)).isEqualByComparingTo("57681.80");
    }

    // ---- profile hash ----

    private static TaxProfile profile(String civil, int children, String wealth, Integer age, String pk) {
        return new TaxProfile(civil, "KONFESSIONSLOS", children, null, bd(wealth), age, bd("0.053"), bd("0.011"),
                bd("0.002425"), bd(pk));
    }

    @Test
    void theHashDependsOnEverythingTheTableDependsOn() {
        TaxProfile base = profile("LEDIG", 0, "0", 27, "250");
        assertThat(base.hash()).isEqualTo(profile("LEDIG", 0, "0", 27, "250").hash());
        assertThat(base.hash()).isNotEqualTo(profile("VERHEIRATET", 0, "0", 27, "250").hash());
        assertThat(base.hash()).isNotEqualTo(profile("LEDIG", 1, "0", 27, "250").hash());
        assertThat(base.hash()).isNotEqualTo(profile("LEDIG", 0, "5000", 27, "250").hash());
        assertThat(base.hash()).isNotEqualTo(profile("LEDIG", 0, "0", 28, "250").hash());
        assertThat(base.hash()).isNotEqualTo(profile("LEDIG", 0, "0", null, "250").hash());
        assertThat(base.hash()).isNotEqualTo(profile("LEDIG", 0, "0", 27, "300").hash());
    }

    @Test
    void theHouseholdHashIgnoresWealthAgeAndDeductions() {
        TaxProfile base = profile("LEDIG", 0, "0", 27, "250");
        assertThat(base.householdHash()).isEqualTo(profile("LEDIG", 0, "9000", 40, "999").householdHash());
        assertThat(base.householdHash()).isNotEqualTo(profile("LEDIG", 1, "0", 27, "250").householdHash());
        assertThat(base.householdHash()).isNotEqualTo(profile("VERHEIRATET", 0, "0", 27, "250").householdHash());
    }

    @Test
    void equalNumbersWithDifferentScaleGiveTheSameHash() {
        assertThat(profile("LEDIG", 0, "1000", 27, "250.00").hash())
                .isEqualTo(profile("LEDIG", 0, "1000.0", 27, "250").hash());
    }

    // ---- age and wealth rounding ----

    @Test
    void ageIsTheAgeOnThe31stOfDecemberOfTheTaxYear() {
        assertThat(TaxProfileService.ageAtYearEnd(LocalDate.of(1999, 12, 31), 2026)).isEqualTo(27);
        assertThat(TaxProfileService.ageAtYearEnd(LocalDate.of(1999, 1, 1), 2026)).isEqualTo(27);
        assertThat(TaxProfileService.ageAtYearEnd(null, 2026)).isNull();
    }

    @Test
    void wealthIsRoundedToThousandsHalfUp() {
        assertThat(WealthService.roundForTax(bd("1499.99"))).isEqualByComparingTo("1000");
        assertThat(WealthService.roundForTax(bd("1500"))).isEqualByComparingTo("2000");
        assertThat(WealthService.roundForTax(bd("0"))).isEqualByComparingTo("0");
        assertThat(WealthService.roundForTax(bd("33999"))).isEqualByComparingTo("34000");
    }

    // ---- HTTP client against a local fake server ----

    private record Fake(HttpServer server, List<String> bodies, List<String> agents, List<String> paths) {
        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }
    }

    private static Fake fake(java.util.function.IntFunction<String[]> answer) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        List<String> bodies = new ArrayList<>();
        List<String> agents = new ArrayList<>();
        List<String> paths = new ArrayList<>();
        AtomicInteger n = new AtomicInteger();
        server.createContext("/", ex -> {
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            agents.add(ex.getRequestHeaders().getFirst("User-Agent"));
            paths.add(ex.getRequestURI().getPath());
            String[] a = answer.apply(n.getAndIncrement()); // {status, body, retryAfter?}
            if (a.length > 2) {
                ex.getResponseHeaders().add("Retry-After", a[2]);
            }
            byte[] out = a[1].getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(Integer.parseInt(a[0]), out.length == 0 ? -1 : out.length);
            if (out.length > 0) {
                ex.getResponseBody().write(out);
            }
            ex.close();
        });
        server.start();
        return new Fake(server, bodies, agents, paths);
    }

    private static TaxRequest request() {
        return new TaxRequest(2025, "888700000", 1, 5, List.of(8), 27, bd(75000), bd(5000), 0, 0, BigDecimal.ZERO);
    }

    @Test
    void theClientSendsOnlyTaxInputsWithAGenericUserAgentAndReadsTheNetTax() throws Exception {
        Fake f = fake(i -> new String[]{"200", "{\"response\":{\"TotalTax\":11072,\"TotalNetTax\":11000}}"});
        try {
            var result = new HttpEstvClient(f.url()).calculate(request());
            assertThat(result.total()).isEqualByComparingTo("11000");
            assertThat(result.available()).isTrue();
            assertThat(f.agents()).containsExactly("personal-budget-planner");
            assertThat(f.paths().get(0)).endsWith("/API_calculateDetailedTaxes");
            String body = f.bodies().get(0);
            assertThat(body).contains("\"TaxYear\":2025").contains("\"TaxLocationID\":888700000")
                    .contains("\"Relationship\":1").contains("\"Confession1\":5").contains("\"Age1\":27")
                    .contains("\"RevenueType1\":2").contains("\"Revenue1\":75000").contains("\"Fortune\":5000")
                    .contains("\"Children\":[{\"Age\":8}]").contains("\"RevenueType2\":0");
        } finally {
            f.server().stop(0);
        }
    }

    @Test
    void allZeroMeansTheYearIsNotPublishedYet() throws Exception {
        Fake f = fake(i -> new String[]{"200", "{\"response\":{\"TotalTax\":0,\"TotalNetTax\":0}}"});
        try {
            assertThat(new HttpEstvClient(f.url()).calculate(request()).available()).isFalse();
        } finally {
            f.server().stop(0);
        }
    }

    @Test
    void status429And503MeanTooManyRequestsAndCarryRetryAfter() throws Exception {
        Fake f = fake(i -> i == 0 ? new String[]{"429", "", "42"} : new String[]{"503", ""});
        try {
            var client = new HttpEstvClient(f.url());
            assertThatThrownBy(() -> client.calculate(request())).isInstanceOfSatisfying(TooManyRequests.class,
                    e -> assertThat(e.retryAfterSeconds()).isEqualTo(42));
            assertThatThrownBy(() -> client.calculate(request())).isInstanceOfSatisfying(TooManyRequests.class,
                    e -> assertThat(e.retryAfterSeconds()).isZero());
        } finally {
            f.server().stop(0);
        }
    }

    @Test
    void otherErrorsAndUnreadableAnswersAreEstvExceptions() throws Exception {
        Fake f = fake(i -> switch (i) {
            case 0 -> new String[]{"500", "oops"};
            case 1 -> new String[]{"200", "not json"};
            default -> new String[]{"200", "{\"other\":1}"};
        });
        try {
            var client = new HttpEstvClient(f.url());
            for (int i = 0; i < 3; i++) {
                assertThatThrownBy(() -> client.calculate(request())).isInstanceOf(EstvException.class)
                        .isNotInstanceOf(TooManyRequests.class);
            }
        } finally {
            f.server().stop(0);
        }
    }

    @Test
    void locationSearchReadsTheLocationIds() throws Exception {
        Fake f = fake(i -> new String[]{"200", "{\"response\":[{\"TaxLocationID\":888700000,\"CantonID\":16,"
                + "\"BfsID\":3293,\"BfsName\":\"\",\"ZipCode\":\"8887\",\"City\":\"Mels\",\"Canton\":\"SG\"}]}"});
        try {
            var found = new HttpEstvClient(f.url()).searchLocation("Mels", 2025);
            assertThat(found).hasSize(1);
            assertThat(found.get(0).locationId()).isEqualTo("888700000");
            assertThat(found.get(0).city()).isEqualTo("Mels");
            assertThat(found.get(0).canton()).isEqualTo("SG");
            assertThat(f.bodies().get(0)).contains("\"Search\":\"Mels\"");
        } finally {
            f.server().stop(0);
        }
    }

    @Test
    void anUnreachableServerIsAnEstvException() {
        assertThatThrownBy(() -> new HttpEstvClient("http://127.0.0.1:1").calculate(request()))
                .isInstanceOf(EstvException.class);
    }
}
