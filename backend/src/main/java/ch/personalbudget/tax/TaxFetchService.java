package ch.personalbudget.tax;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.MunicipalityRow;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.TaxTableRow;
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
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fills missing tax tables from the ESTV calculator, politely: one request at a time, a pause between requests
 * (5 s, longer after "too many requests"), in the background, and it gives up after 3 failures in a row.
 *
 * <p>A table is keyed by the yearly net income: for every net step the ESTV is asked for the tax on exactly that
 * net income. Rows are saved one by one; the table is only complete (status OK, used for the calculation)
 * when every step is there. An interrupted job simply continues with the missing steps.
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

    /** One table that has to exist. */
    public record Need(ScenarioRow scenario, MunicipalityRow municipality, TaxProfile profile) {
    }

    private final EstvClient client;
    private final PeopleRepo people;
    private final ScenarioRepo scenarios;
    private final TaxProfileService profiles;
    private final FetchThrottle throttle;
    private final Sleeper sleeper;
    private final Clock clock;
    private final List<BigDecimal> steps;
    private final Duration retryAfterFailure;
    private final Duration retryYearMissing;
    private final boolean enabled;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "tax-fetch");
        t.setDaemon(true);
        return t;
    });
    private boolean firstRequestDone;
    /** Checks per user that are waiting for the worker or running, and the table being filled right now. */
    private final Map<Long, Integer> pendingChecks = new ConcurrentHashMap<>();
    private volatile Long activeTableId;

    @Autowired
    public TaxFetchService(EstvClient client, PeopleRepo people, ScenarioRepo scenarios, TaxProfileService profiles,
                           Clock clock,
                           @Value("${app.tax.fetch-enabled:true}") boolean enabled,
                           @Value("${app.tax.from:65000}") int from,
                           @Value("${app.tax.to:140000}") int to,
                           @Value("${app.tax.step:2500}") int step,
                           @Value("${app.tax.delay:PT5S}") Duration delay,
                           @Value("${app.tax.max-delay:PT5M}") Duration maxDelay,
                           @Value("${app.tax.retry-after-failure:PT6H}") Duration retryAfterFailure,
                           @Value("${app.tax.retry-year-missing:P14D}") Duration retryYearMissing) {
        this(client, people, scenarios, profiles, clock, enabled, steps(from, to, step),
                new FetchThrottle(delay, maxDelay, 10), d -> Thread.sleep(d.toMillis()), retryAfterFailure,
                retryYearMissing);
    }

    TaxFetchService(EstvClient client, PeopleRepo people, ScenarioRepo scenarios, TaxProfileService profiles,
                    Clock clock, boolean enabled, List<BigDecimal> steps, FetchThrottle throttle, Sleeper sleeper,
                    Duration retryAfterFailure, Duration retryYearMissing) {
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

    @PreDestroy
    void shutdown() {
        worker.shutdownNow();
    }

    // ---- what has to be fetched ----

    /** The tables the scenarios of a user need (own municipality, year and profile), without duplicates. */
    public List<Need> needs(long userId) {
        List<Need> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (ScenarioRow s : scenarios.list(userId)) {
            if (s.municipalityId() == null) {
                continue;
            }
            TaxProfile profile = profiles.profile(s);
            Optional<MunicipalityRow> municipality = people.findMunicipality(userId, s.municipalityId());
            if (municipality.isEmpty()) {
                continue;
            }
            if (seen.add(s.municipalityId() + "/" + s.year() + "/" + profile.hash())) {
                result.add(new Need(s, municipality.get(), profile));
            }
        }
        return result;
    }

    /**
     * Asks the background worker to look at the tables of this user. Cheap to call after every change of
     * tax-relevant data. With force, tables that failed recently are retried now.
     */
    public void requestCheck(long userId, boolean force) {
        if (!enabled) {
            return;
        }
        pendingChecks.merge(userId, 1, Integer::sum);
        worker.submit(() -> {
            try {
                checkUser(userId, force);
            } catch (RuntimeException e) {
                log.error("Tax table check for user {} failed", userId, e);
            } finally {
                pendingChecks.computeIfPresent(userId, (id, n) -> n > 1 ? n - 1 : null);
            }
        });
    }

    /** True while the rows of this table are being fetched. */
    public boolean isLoading(long tableId) {
        Long active = activeTableId;
        return active != null && active == tableId;
    }

    /** True while a check of this user's tables is waiting or running. */
    public boolean isCheckPending(long userId) {
        return pendingChecks.containsKey(userId);
    }

    /** Fetches every missing table of the user that is due. Runs in the calling thread. */
    public void checkUser(long userId, boolean force) {
        if (!enabled) {
            return;
        }
        for (Need need : needs(userId)) {
            Optional<TaxTableRow> table = people.findTaxTable(userId, need.municipality().id(),
                    need.scenario().year(), need.profile().hash());
            if (table.isPresent() && "OK".equals(table.get().status())) {
                continue;
            }
            if (table.isPresent() && !force && !due(table.get())) {
                continue;
            }
            if (!fetch(userId, need)) {
                // the service is unhappy: do not keep knocking with the next table of this check
                break;
            }
        }
    }

    /** The retry rule for a table that is not complete. */
    boolean due(TaxTableRow t) {
        if (t.lastAttemptAt() == null || t.lastError() == null || NO_BIRTHDAY.equals(t.lastError())) {
            return true; // never tried, interrupted, or waiting for the birthday (costs no request)
        }
        Duration wait = YEAR_NOT_AVAILABLE.equals(t.lastError()) ? retryYearMissing : retryAfterFailure;
        return !clock.instant().isBefore(t.lastAttemptAt().plus(wait));
    }

    // ---- the fetch itself ----

    /** Returns false if the service refused or failed (so callers can stop), true otherwise. */
    boolean fetch(long userId, Need need) {
        MunicipalityRow municipality = need.municipality();
        ScenarioRow s = need.scenario();
        TaxProfile p = need.profile();
        long tableId = people.ensureFetchingTable(userId, municipality.id(), s.year(), p.hash(), p.householdHash());
        int failuresBefore = people.findTaxTable(userId, municipality.id(), s.year(), p.hash()).orElseThrow()
                .failures();
        if (p.age() == null) {
            people.recordAttempt(tableId, failuresBefore, NO_BIRTHDAY, clock.instant());
            return true;
        }
        int failures = 0;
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
                while (true) {
                    pause();
                    try {
                        result = client.calculate(request(locationId, s.year(), p, net));
                        throttle.success();
                        break;
                    } catch (TooManyRequests e) {
                        throttle.tooManyRequests(Duration.ofSeconds(e.retryAfterSeconds()));
                        if (++failures >= MAX_FAILURES_IN_A_ROW) {
                            giveUp(tableId, failuresBefore, TOO_MANY_REQUESTS, e);
                            return false;
                        }
                    } catch (EstvException e) {
                        if (++failures >= MAX_FAILURES_IN_A_ROW) {
                            giveUp(tableId, failuresBefore, ESTV_ERROR, e);
                            return false;
                        }
                    }
                }
                failures = 0;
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

    private void giveUp(long tableId, int failuresBefore, String code, EstvException e) {
        log.warn("Tax table fetch stopped ({}): {}", code, e.getMessage());
        people.recordAttempt(tableId, failuresBefore + 1, code, clock.instant());
    }

    private record Located(String id, String error) {
    }

    /** The ESTV location id of the municipality; looked up once and saved. id is null with an error code if unclear. */
    private Located locationId(MunicipalityRow m, int year) throws InterruptedException {
        if (m.estvId() != null && !m.estvId().isBlank()) {
            return new Located(m.estvId(), null);
        }
        pause();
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

    /** One pause before every request but the very first one of the process. */
    private void pause() throws InterruptedException {
        if (firstRequestDone) {
            sleeper.sleep(throttle.delay());
        }
        firstRequestDone = true;
    }

    /** The request for one net income step. */
    TaxRequest request(String locationId, int year, TaxProfile p, BigDecimal netYearly) {
        BigDecimal net = netYearly.setScale(0, RoundingMode.HALF_UP);
        int confession = confession(p.denomination());
        boolean married = "VERHEIRATET".equals(p.civilStatus());
        List<Integer> children = java.util.Collections.nCopies(p.children(), CHILD_AGE);
        BigDecimal partner = p.partnerIncome() == null ? BigDecimal.ZERO
                : p.partnerIncome().setScale(0, RoundingMode.HALF_UP);
        return new TaxRequest(year, locationId, relationship(p.civilStatus()), confession, children, p.age(), net,
                p.wealth(), married ? confession : 0, married ? p.age() : 0, married ? partner : BigDecimal.ZERO);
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
