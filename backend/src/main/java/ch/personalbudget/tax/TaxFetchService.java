package ch.personalbudget.tax;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.MunicipalityRow;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.TaxTableRow;
import ch.personalbudget.data.Rows.WealthTableRow;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.tax.EstvClient.EstvException;
import ch.personalbudget.tax.EstvClient.Location;
import ch.personalbudget.tax.EstvClient.TaxRequest;
import ch.personalbudget.tax.EstvClient.TaxResult;
import ch.personalbudget.tax.EstvClient.TooManyRequests;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fills missing tax tables from the ESTV calculator, politely: one request at a time, a pause between requests
 * (5 s, longer after "too many requests"), at most {@link RequestBudget#perHour()} requests in any hour, in the
 * background, and it gives up after 3 failures in a row.
 *
 * <p>There are two kinds of table. The income table is keyed by the yearly net income: for every net step the ESTV
 * is asked for the tax on exactly that net income, at wealth 0. The wealth table is keyed by wealth: for every step
 * of CHF 20'000 up to CHF 600'000 the ESTV is asked at income 0 and the wealth tax is read from the answer.
 * Rows are saved one by one; a table is only complete (status OK, used for the calculation) when every step is
 * there. An interrupted job simply continues with the missing steps.
 *
 * <p>The tables that are missing form a queue in a fixed order: the current year of the budget in use first, its
 * income table then its wealth table, then the other budgets and years.
 */
@Service
public class TaxFetchService {

    /** Codes in tax_table.last_error. */
    public static final String YEAR_NOT_AVAILABLE = "YEAR_NOT_AVAILABLE";
    public static final String NO_BIRTHDAY = "NO_BIRTHDAY";
    public static final String LOCATION_NOT_FOUND = "LOCATION_NOT_FOUND";
    public static final String LOCATION_AMBIGUOUS = "LOCATION_AMBIGUOUS";
    public static final String TOO_MANY_REQUESTS = "TOO_MANY_REQUESTS";
    public static final String ESTV_ERROR = "ESTV_ERROR";

    private static final Logger log = LoggerFactory.getLogger(TaxFetchService.class);

    /** The ESTV needs the age of every child; ours are unknown, a child's deduction hardly depends on it. */
    static final int CHILD_AGE = 8;
    private static final int MAX_FAILURES_IN_A_ROW = 3;

    /** Pause between requests; replaced in tests. */
    public interface Sleeper {
        void sleep(Duration d) throws InterruptedException;
    }

    /** One income table (and the wealth table of its household) that has to exist. */
    public record Need(ScenarioRow scenario, MunicipalityRow municipality, TaxProfile profile) {
    }

    public enum Kind { INCOME, WEALTH }

    /** One table to fetch: the income table of a profile, or the wealth table of a household. */
    public record Job(Kind kind, Need need) {
        /** The same key as {@link #key(Kind, long, int, String)}. */
        public String key() {
            return TaxFetchService.key(kind, need.municipality().id(), need.scenario().year(),
                    kind == Kind.INCOME ? need.profile().hash() : need.profile().householdHash());
        }
    }

    /** Where a table stands in the queue and when it is expected to start and to be done. */
    public record QueueInfo(int position, int length, long startsInSeconds, long doneInSeconds) {
    }

    /** Why nothing is being fetched right now, and until when. reason: BUDGET or TOO_MANY_REQUESTS. */
    public record Pause(Instant until, String reason) {
    }

    public static String key(Kind kind, long municipalityId, int year, String hash) {
        return kind + "/" + municipalityId + "/" + year + "/" + hash;
    }

    /** The table of a job as stored: rows so far and how the last attempt went. */
    private record Progress(Long id, String status, Instant lastAttemptAt, String lastError, int failures,
                            int rows) {
        boolean complete() {
            return "OK".equals(status);
        }
    }

    /** A request that failed three times in a row. */
    private static final class Stop extends Exception {
        final String code;

        Stop(String code, EstvException cause) {
            super(cause.getMessage(), cause);
            this.code = code;
        }
    }

    private final EstvClient client;
    private final PeopleRepo people;
    private final ScenarioRepo scenarios;
    private final TaxProfileService profiles;
    private final FetchThrottle throttle;
    private final Sleeper sleeper;
    private final Clock clock;
    private final List<BigDecimal> steps;
    private final List<BigDecimal> wealthSteps;
    private final RequestBudget budget;
    private final Duration retryAfterFailure;
    private final Duration retryYearMissing;
    private final boolean enabled;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "tax-fetch");
        t.setDaemon(true);
        return t;
    });
    private boolean firstRequestDone;
    /** Checks that are waiting for the worker or running, and the table being filled right now. */
    private final AtomicInteger pendingChecks = new AtomicInteger();
    private volatile Long activeTableId;
    private volatile Long activeWealthTableId;
    /** Set while the worker sleeps because the limit per hour is used up. */
    private volatile Instant budgetPausedUntil;

    @Autowired
    public TaxFetchService(EstvClient client, PeopleRepo people, ScenarioRepo scenarios, TaxProfileService profiles,
                           Clock clock, RequestBudget budget,
                           @Value("${app.tax.fetch-enabled:true}") boolean enabled,
                           @Value("${app.tax.from:65000}") int from,
                           @Value("${app.tax.to:140000}") int to,
                           @Value("${app.tax.step:2500}") int step,
                           @Value("${app.tax.wealth-step:20000}") int wealthStep,
                           @Value("${app.tax.wealth-to:600000}") int wealthTo,
                           @Value("${app.tax.delay:PT5S}") Duration delay,
                           @Value("${app.tax.max-delay:PT5M}") Duration maxDelay,
                           @Value("${app.tax.retry-after-failure:PT6H}") Duration retryAfterFailure,
                           @Value("${app.tax.retry-year-missing:P14D}") Duration retryYearMissing) {
        // a little jitter, so the requests do not come like a clock
        this(client, people, scenarios, profiles, clock, budget, enabled, steps(from, to, step),
                steps(wealthStep, wealthTo, wealthStep), new FetchThrottle(delay, maxDelay, 10),
                d -> Thread.sleep(d.toMillis() + ThreadLocalRandom.current().nextLong(1000)), retryAfterFailure,
                retryYearMissing);
    }

    TaxFetchService(EstvClient client, PeopleRepo people, ScenarioRepo scenarios, TaxProfileService profiles,
                    Clock clock, RequestBudget budget, boolean enabled, List<BigDecimal> steps,
                    List<BigDecimal> wealthSteps, FetchThrottle throttle, Sleeper sleeper,
                    Duration retryAfterFailure, Duration retryYearMissing) {
        this.budget = budget;
        this.wealthSteps = wealthSteps;
        this.client = client;
        this.people = people;
        this.scenarios = scenarios;
        this.profiles = profiles;
        this.clock = clock;
        this.enabled = enabled;
        this.steps = steps;
        this.throttle = throttle;
        this.sleeper = sleeper;
        this.retryAfterFailure = retryAfterFailure;
        this.retryYearMissing = retryYearMissing;
    }

    /** The net income steps of a table: from, from+step, ... up to and including to. */
    public static List<BigDecimal> steps(int from, int to, int step) {
        if (step <= 0 || from > to) {
            throw new IllegalArgumentException("invalid tax table range");
        }
        List<BigDecimal> list = new ArrayList<>();
        for (int income = from; income <= to; income += step) {
            list.add(BigDecimal.valueOf(income));
        }
        return List.copyOf(list);
    }

    public List<BigDecimal> steps() {
        return steps;
    }

    public List<BigDecimal> wealthSteps() {
        return wealthSteps;
    }

    @PreDestroy
    void shutdown() {
        worker.shutdownNow();
    }

    // ---- what has to be fetched ----

    /**
     * The tables the scenarios need (own municipality, year and profile), without duplicates, in the order they are
     * fetched: the budget in use first, its current year first, then the others.
     */
    public List<Need> needs() {
        int thisYear = LocalDate.now(clock).getYear();
        List<ScenarioRow> sorted = new ArrayList<>(scenarios.list());
        sorted.sort(Comparator.comparing((ScenarioRow s) -> !s.isBase())
                .thenComparing(s -> s.year() != thisYear).thenComparing(ScenarioRow::year));
        List<Need> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (ScenarioRow s : sorted) {
            if (s.municipalityId() == null) {
                continue;
            }
            TaxProfile profile = profiles.profile(s);
            Optional<MunicipalityRow> municipality = people.findMunicipality(s.municipalityId());
            if (municipality.isEmpty()) {
                continue;
            }
            if (seen.add(s.municipalityId() + "/" + s.year() + "/" + profile.hash())) {
                result.add(new Need(s, municipality.get(), profile));
            }
        }
        return result;
    }

    /** Every table that has to exist, in fetch order: per need the income table, then the wealth table (once per household). */
    public List<Job> jobs() {
        List<Job> result = new ArrayList<>();
        Set<String> wealthSeen = new HashSet<>();
        for (Need need : needs()) {
            result.add(new Job(Kind.INCOME, need));
            if (wealthSeen.add(key(Kind.WEALTH, need.municipality().id(), need.scenario().year(),
                    need.profile().householdHash()))) {
                result.add(new Job(Kind.WEALTH, need));
            }
        }
        return result;
    }

    private Progress progress(Job job) {
        Need n = job.need();
        if (job.kind() == Kind.INCOME) {
            return people.findTaxTable(n.municipality().id(), n.scenario().year(), n.profile().hash())
                    .map(t -> new Progress(t.id(), t.status(), t.lastAttemptAt(), t.lastError(), t.failures(),
                            people.taxRowsOf(t.id()).size()))
                    .orElse(new Progress(null, null, null, null, 0, 0));
        }
        return people.findWealthTable(n.municipality().id(), n.scenario().year(), n.profile().householdHash())
                .map(t -> new Progress(t.id(), t.status(), t.lastAttemptAt(), t.lastError(), t.failures(),
                        people.wealthRowsOf(t.id()).size()))
                .orElse(new Progress(null, null, null, null, 0, 0));
    }

    /**
     * Asks the background worker to look at the tables. Cheap to call after every change of
     * tax-relevant data. With force, tables that failed recently are retried now.
     */
    public void requestCheck(boolean force) {
        if (!enabled) {
            return;
        }
        pendingChecks.incrementAndGet();
        worker.submit(() -> {
            try {
                checkUser(force);
            } catch (RuntimeException e) {
                log.error("Tax table check failed", e);
            } finally {
                pendingChecks.decrementAndGet();
            }
        });
    }

    /** True while the rows of this income table are being fetched. */
    public boolean isLoading(long tableId) {
        Long active = activeTableId;
        return active != null && active == tableId;
    }

    /** True while the rows of this wealth table are being fetched. */
    public boolean isWealthLoading(long tableId) {
        Long active = activeWealthTableId;
        return active != null && active == tableId;
    }

    /** True while a check of the tables is waiting or running. */
    public boolean isCheckPending() {
        return pendingChecks.get() > 0;
    }

    /** Fetches every missing table that is due, in queue order. Runs in the calling thread. */
    public void checkUser(boolean force) {
        if (!enabled) {
            return;
        }
        for (Job job : jobs()) {
            Progress p = progress(job);
            if (p.complete()) {
                continue;
            }
            if (p.id() != null && !force && !due(p)) {
                continue;
            }
            boolean ok = job.kind() == Kind.INCOME ? fetch(job.need()) : fetchWealth(job.need());
            if (!ok) {
                // the service is unhappy: do not keep knocking with the next table of this check
                break;
            }
        }
    }

    /** The retry rule for a table that is not complete. */
    boolean due(TaxTableRow t) {
        return due(new Progress(t.id(), t.status(), t.lastAttemptAt(), t.lastError(), t.failures(), 0));
    }

    private boolean due(Progress t) {
        if (t.lastAttemptAt() == null || t.lastError() == null || NO_BIRTHDAY.equals(t.lastError())) {
            return true; // never tried, interrupted, or waiting for the birthday (costs no request)
        }
        Duration wait = YEAR_NOT_AVAILABLE.equals(t.lastError()) ? retryYearMissing : retryAfterFailure;
        return !clock.instant().isBefore(t.lastAttemptAt().plus(wait));
    }

    // ---- the queue and its estimates ----

    /** What is not fetched yet, what is due and what costs requests: in the order of {@link #jobs()}. */
    public Map<String, QueueInfo> queue() {
        record Entry(Job job, int requests) {
        }
        List<Entry> entries = new ArrayList<>();
        Set<Long> locationKnown = new HashSet<>();
        for (Job job : jobs()) {
            Progress p = progress(job);
            if (p.complete() || job.need().profile().age() == null || (p.id() != null && !due(p))) {
                continue;
            }
            int total = job.kind() == Kind.INCOME ? steps.size() : wealthSteps.size();
            MunicipalityRow m = job.need().municipality();
            boolean lookup = (m.estvId() == null || m.estvId().isBlank()) && locationKnown.add(m.id());
            entries.add(new Entry(job, Math.max(0, total - p.rows()) + (lookup ? 1 : 0)));
        }
        Instant now = clock.instant();
        Instant notBefore = budgetPausedUntil != null && budgetPausedUntil.isAfter(now) ? budgetPausedUntil : now;
        List<Instant> recent = budget.recent();
        Duration perRequest = throttle.delay().plusSeconds(1);
        Map<String, QueueInfo> result = new LinkedHashMap<>();
        int ahead = 0;
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            Instant starts = QueueForecast.finish(recent, budget.perHour(), perRequest, now, notBefore, ahead);
            ahead += e.requests();
            Instant done = QueueForecast.finish(recent, budget.perHour(), perRequest, now, notBefore, ahead);
            result.put(e.job().key(), new QueueInfo(i + 1, entries.size(), seconds(now, starts), seconds(now, done)));
        }
        return result;
    }

    private static long seconds(Instant from, Instant to) {
        return Math.max(0, Duration.between(from, to).toSeconds());
    }

    /** The reason nothing is going out for a while, if there is one. */
    public Optional<Pause> pause() {
        Instant now = clock.instant();
        Instant budgetUntil = budgetPausedUntil;
        if (budgetUntil != null && budgetUntil.isAfter(now)) {
            return Optional.of(new Pause(budgetUntil, "BUDGET"));
        }
        Instant latest = null;
        List<Instant> attempts = new ArrayList<>();
        people.incompleteTables().stream().filter(t -> TOO_MANY_REQUESTS.equals(t.lastError()))
                .forEach(t -> attempts.add(t.lastAttemptAt()));
        people.incompleteWealthTables().stream().filter(t -> TOO_MANY_REQUESTS.equals(t.lastError()))
                .forEach(t -> attempts.add(t.lastAttemptAt()));
        for (Instant a : attempts) {
            Instant until = a == null ? null : a.plus(retryAfterFailure);
            if (until != null && until.isAfter(now) && (latest == null || until.isAfter(latest))) {
                latest = until;
            }
        }
        return Optional.ofNullable(latest).map(u -> new Pause(u, TOO_MANY_REQUESTS));
    }

    // ---- the fetch itself ----

    /** Fetches the income table of a need. Returns false if the service refused or failed (so callers can stop). */
    boolean fetch(Need need) {
        MunicipalityRow municipality = need.municipality();
        ScenarioRow s = need.scenario();
        TaxProfile p = need.profile();
        long tableId = people.ensureFetchingTable(municipality.id(), s.year(), p.hash(), p.householdHash());
        int failuresBefore = people.findTaxTable(municipality.id(), s.year(), p.hash()).orElseThrow()
                .failures();
        if (p.age() == null) {
            people.recordAttempt(tableId, failuresBefore, NO_BIRTHDAY, clock.instant());
            return true;
        }
        activeTableId = tableId;
        try {
            Located located = locationId(municipality, s.year());
            if (located.id() == null) {
                people.recordAttempt(tableId, failuresBefore + 1, located.error(), clock.instant());
                return located.error().equals(LOCATION_NOT_FOUND) || located.error().equals(LOCATION_AMBIGUOUS);
            }
            String locationId = located.id();
            Set<BigDecimal> have = new LinkedHashSet<>();
            people.taxRowsOf(tableId).forEach(r -> have.add(r.income().stripTrailingZeros()));
            for (BigDecimal net : steps) {
                if (have.contains(net.stripTrailingZeros())) {
                    continue;
                }
                TaxResult result;
                try {
                    result = ask(request(locationId, s.year(), p, net, BigDecimal.ZERO));
                } catch (Stop stop) {
                    giveUp(tableId, failuresBefore, stop, false);
                    return false;
                }
                if (!result.available()) {
                    people.recordAttempt(tableId, failuresBefore, YEAR_NOT_AVAILABLE, clock.instant());
                    log.info("ESTV has no tax rates for {} yet", s.year());
                    return true;
                }
                people.addTaxRow(tableId, net, result.total());
            }
            people.markTableComplete(tableId, clock.instant());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            activeTableId = null;
        }
    }

    /**
     * Fetches the wealth table of the household of a need: income 0, the wealth tax read from the answer. The highest
     * wealth is asked first: all zero there means the ESTV has no rates for the year yet (a low wealth at income 0
     * is legitimately 0, so only the highest one tells).
     */
    boolean fetchWealth(Need need) {
        MunicipalityRow municipality = need.municipality();
        ScenarioRow s = need.scenario();
        TaxProfile p = need.profile();
        long tableId = people.ensureWealthTable(municipality.id(), s.year(), p.householdHash());
        int failuresBefore = people.findWealthTable(municipality.id(), s.year(), p.householdHash()).orElseThrow()
                .failures();
        if (p.age() == null) {
            people.recordWealthAttempt(tableId, failuresBefore, NO_BIRTHDAY, clock.instant());
            return true;
        }
        activeWealthTableId = tableId;
        try {
            Located located = locationId(municipality, s.year());
            if (located.id() == null) {
                people.recordWealthAttempt(tableId, failuresBefore + 1, located.error(), clock.instant());
                return located.error().equals(LOCATION_NOT_FOUND) || located.error().equals(LOCATION_AMBIGUOUS);
            }
            Set<BigDecimal> have = new LinkedHashSet<>();
            people.wealthRowsOf(tableId).forEach(r -> have.add(r.wealth().stripTrailingZeros()));
            BigDecimal highest = wealthSteps.get(wealthSteps.size() - 1);
            List<BigDecimal> order = new ArrayList<>();
            order.add(highest);
            wealthSteps.stream().filter(w -> !w.equals(highest)).forEach(order::add);
            for (BigDecimal wealth : order) {
                if (have.contains(wealth.stripTrailingZeros())) {
                    continue;
                }
                TaxResult result;
                try {
                    result = ask(request(located.id(), s.year(), p, BigDecimal.ZERO, wealth));
                } catch (Stop stop) {
                    giveUp(tableId, failuresBefore, stop, true);
                    return false;
                }
                if (wealth.equals(highest) && !result.available()) {
                    people.recordWealthAttempt(tableId, failuresBefore, YEAR_NOT_AVAILABLE, clock.instant());
                    log.info("ESTV has no wealth tax rates for {} yet", s.year());
                    return true;
                }
                people.addWealthRow(tableId, wealth, result.wealthTax());
            }
            people.markWealthTableComplete(tableId, clock.instant());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            activeWealthTableId = null;
        }
    }

    /** One calculation, tried up to three times; the pause, the limit per hour and the backoff are applied. */
    private TaxResult ask(TaxRequest request) throws InterruptedException, Stop {
        int failures = 0;
        while (true) {
            beforeRequest();
            try {
                TaxResult result = client.calculate(request);
                throttle.success();
                return result;
            } catch (TooManyRequests e) {
                throttle.tooManyRequests(Duration.ofSeconds(e.retryAfterSeconds()));
                if (++failures >= MAX_FAILURES_IN_A_ROW) {
                    throw new Stop(TOO_MANY_REQUESTS, e);
                }
            } catch (EstvException e) {
                if (++failures >= MAX_FAILURES_IN_A_ROW) {
                    throw new Stop(ESTV_ERROR, e);
                }
            }
        }
    }

    private void giveUp(long tableId, int failuresBefore, Stop stop, boolean wealth) {
        log.warn("Tax table fetch stopped ({}): {}", stop.code, stop.getMessage());
        if (wealth) {
            people.recordWealthAttempt(tableId, failuresBefore + 1, stop.code, clock.instant());
        } else {
            people.recordAttempt(tableId, failuresBefore + 1, stop.code, clock.instant());
        }
    }

    private record Located(String id, String error) {
    }

    /** The ESTV location id of the municipality; looked up once and saved. id is null with an error code if unclear. */
    private Located locationId(MunicipalityRow m, int year) throws InterruptedException {
        if (m.estvId() != null && !m.estvId().isBlank()) {
            return new Located(m.estvId(), null);
        }
        beforeRequest();
        List<Location> found;
        try {
            found = client.searchLocation(m.name(), year);
            throttle.success();
        } catch (TooManyRequests e) {
            throttle.tooManyRequests(Duration.ofSeconds(e.retryAfterSeconds()));
            return new Located(null, TOO_MANY_REQUESTS);
        } catch (EstvException e) {
            return new Located(null, ESTV_ERROR);
        }
        List<Location> matches = found.stream()
                .filter(l -> m.canton() == null || m.canton().isBlank() || m.canton().equalsIgnoreCase(l.canton()))
                .toList();
        if (matches.size() > 1) {
            matches = matches.stream().filter(l -> l.city().equalsIgnoreCase(m.name().trim())).toList();
        }
        if (matches.isEmpty()) {
            return new Located(null, LOCATION_NOT_FOUND);
        }
        if (matches.size() > 1) {
            return new Located(null, LOCATION_AMBIGUOUS);
        }
        String id = matches.get(0).locationId();
        people.setMunicipalityEstvId(m.id(), id);
        return new Located(id, null);
    }

    /** Before every request: a pause (but not before the very first one of the process), then the limit per hour. */
    private void beforeRequest() throws InterruptedException {
        if (firstRequestDone) {
            sleeper.sleep(throttle.delay());
        }
        firstRequestDone = true;
        Duration wait = budget.waitTime();
        if (!wait.isZero()) {
            budgetPausedUntil = clock.instant().plus(wait);
            log.info("Request limit of {} per hour reached, waiting {}", budget.perHour(), wait);
            try {
                sleeper.sleep(wait);
            } finally {
                budgetPausedUntil = null;
            }
        }
        budget.record();
    }

    /** The request for one net income step and wealth. */
    TaxRequest request(String locationId, int year, TaxProfile p, BigDecimal netYearly, BigDecimal wealth) {
        BigDecimal net = netYearly.setScale(0, RoundingMode.HALF_UP);
        int confession = confession(p.denomination());
        boolean married = "VERHEIRATET".equals(p.civilStatus());
        List<Integer> children = java.util.Collections.nCopies(p.children(), CHILD_AGE);
        return new TaxRequest(year, locationId, relationship(p.civilStatus()), confession, children, p.age(), net,
                wealth, married ? confession : 0, married ? p.age() : 0, BigDecimal.ZERO);
    }

    /** ESTV codes: 1 single, 2 married, 4 registered partnership (divorced and widowed are taxed as single). */
    static int relationship(String civilStatus) {
        return switch (civilStatus) {
            case "VERHEIRATET" -> 2;
            case "EINGETRAGENE_PARTNERSCHAFT" -> 4;
            default -> 1;
        };
    }

    /** ESTV codes: 1 reformed, 2 roman catholic, 3 christ catholic, 4 none, 5 others. */
    static int confession(String denomination) {
        return switch (denomination) {
            case "REFORMIERT" -> 1;
            case "ROEMISCH_KATHOLISCH" -> 2;
            case "CHRISTKATHOLISCH" -> 3;
            case "ANDERE" -> 5;
            default -> 4;
        };
    }
}
