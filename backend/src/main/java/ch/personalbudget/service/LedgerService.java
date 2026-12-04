package ch.personalbudget.service;

import ch.personalbudget.data.LedgerRepo;
import ch.personalbudget.data.Rows.LedgerEntryRow;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.TargetRow;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.service.CalculationService.Calculation;
import ch.personalbudget.service.CalculationService.Projection;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Savings ledger: the real balance of every fund (the savings targets of the base scenario and the pillar 3a).
 * At each month-end the app books the monthly amounts of the base budget as they are then; booked amounts are never
 * rewritten. You add deposits, withdrawals and corrections yourself. Missed month-ends are caught up later.
 */
@Service
public class LedgerService {

    public static final String PILLAR_3A = CalculationService.PILLAR_3A;

    private static final int MAX_CATCH_UP_MONTHS = 600;

    public record Fund(String name, BigDecimal balance, boolean emergency, boolean inBaseBudget) {
    }

    public record State(boolean started, LocalDate startedOn, List<Fund> funds, String bookingError) {
    }

    public record HistoryPoint(String month, boolean partial, Map<String, BigDecimal> balances) {
    }

    public record ProjectionPoint(String month, Map<String, BigDecimal> balances) {
    }

    public record Chart(boolean started, LocalDate startedOn, List<String> funds, List<HistoryPoint> history,
                        List<ProjectionPoint> projection, BigDecimal emergencyTarget, String emergencyFund,
                        String projectionError) {
    }

    public enum Horizon { THIS_YEAR, NEXT_YEAR, FIVE_YEARS }

    private final LedgerRepo repo;
    private final ScenarioRepo scenarios;
    private final CalculationService calculation;
    private final Clock clock;

    public LedgerService(LedgerRepo repo, ScenarioRepo scenarios, CalculationService calculation, Clock clock) {
        this.repo = repo;
        this.scenarios = scenarios;
        this.calculation = calculation;
        this.clock = clock;
    }

    // ---- state ----

    public State state(long userId, String bookingError) {
        Optional<LocalDate> started = repo.startedOn(userId);
        List<TargetRow> baseTargets = baseTargets(userId);
        String emergency = baseTargets.stream().filter(TargetRow::emergencyFund).map(TargetRow::name).findFirst()
                .orElse(null);
        Map<String, BigDecimal> balances = repo.balances(userId);

        Set<String> names = new LinkedHashSet<>(currentFunds(baseTargets));
        names.addAll(balances.keySet());
        List<Fund> funds = new ArrayList<>();
        Set<String> current = new LinkedHashSet<>(currentFunds(baseTargets));
        for (String name : names) {
            funds.add(new Fund(name, balances.getOrDefault(name, BigDecimal.ZERO), name.equals(emergency),
                    current.contains(name)));
        }
        return new State(started.isPresent(), started.orElse(null), funds, bookingError);
    }

    public List<LedgerEntryRow> entries(long userId) {
        return repo.entries(userId);
    }

    // ---- starting and manual entries ----

    /** Opening balances, once. Funds that are not listed start at 0. Booking begins with the next month-end. */
    public void open(long userId, Map<String, BigDecimal> balances) {
        if (repo.startedOn(userId).isPresent()) {
            throw error(HttpStatus.CONFLICT, "LEDGER_ALREADY_STARTED");
        }
        Set<String> funds = new LinkedHashSet<>(currentFunds(baseTargets(userId)));
        for (Map.Entry<String, BigDecimal> e : balances.entrySet()) {
            if (!funds.contains(e.getKey())) {
                throw error(HttpStatus.BAD_REQUEST, "UNKNOWN_FUND");
            }
            if (e.getValue().signum() < 0) {
                throw error(HttpStatus.BAD_REQUEST, "NEGATIVE_BALANCE");
            }
        }
        LocalDate today = today();
        Map<String, BigDecimal> starts = startBalances(userId);
        for (String fund : funds) {
            repo.insert(userId, fund, "OPENING", today,
                    balances.getOrDefault(fund, starts.getOrDefault(fund, BigDecimal.ZERO)), null, false);
        }
    }

    /** Start balance of every position of the base budget that has one (the emergency fund falls back to its tracked balance). */
    private Map<String, BigDecimal> startBalances(long userId) {
        Map<String, BigDecimal> starts = new LinkedHashMap<>();
        Optional<ScenarioRow> base = scenarios.findBase(userId);
        for (TargetRow t : baseTargets(userId)) {
            if (t.startBalance() != null) {
                starts.put(t.name(), t.startBalance());
            } else if (t.emergencyFund() && base.isPresent()) {
                starts.put(t.name(), base.get().emergencyBalance());
            }
        }
        return starts;
    }

    /**
     * After the positions of the base budget were saved: a position that is new to the started ledger and has a
     * start balance gets that balance as an opening entry (today). Nothing happens before the ledger is started.
     */
    public void syncStartBalances(long userId) {
        if (repo.startedOn(userId).isEmpty()) {
            return;
        }
        Map<String, BigDecimal> existing = repo.balances(userId);
        for (TargetRow t : baseTargets(userId)) {
            if (t.startBalance() != null && t.startBalance().signum() > 0 && !existing.containsKey(t.name())) {
                repo.insert(userId, t.name(), "OPENING", today(), t.startBalance(), null, false);
            }
        }
    }

    /**
     * Sets a fund to a new balance: the difference is booked as a deposit or a withdrawal (note "Neuer Stand").
     * Returns the signed amount that was booked (0 = nothing to do).
     */
    public BigDecimal setBalance(long userId, String fund, BigDecimal newBalance) {
        if (repo.startedOn(userId).isEmpty()) {
            throw error(HttpStatus.CONFLICT, "LEDGER_NOT_STARTED");
        }
        if (newBalance.signum() < 0) {
            throw error(HttpStatus.BAD_REQUEST, "NEGATIVE_BALANCE");
        }
        Set<String> known = new LinkedHashSet<>(currentFunds(baseTargets(userId)));
        known.addAll(repo.balances(userId).keySet());
        if (!known.contains(fund)) {
            throw error(HttpStatus.BAD_REQUEST, "UNKNOWN_FUND");
        }
        BigDecimal delta = newBalance.subtract(repo.balance(userId, fund).orElse(BigDecimal.ZERO));
        if (delta.signum() != 0) {
            repo.insert(userId, fund, delta.signum() > 0 ? "DEPOSIT" : "WITHDRAWAL", today(), delta, "Neuer Stand", false);
        }
        return delta;
    }

    /** kind is DEPOSIT, WITHDRAWAL (amount > 0 for both) or CORRECTION (signed, not 0). */
    public LedgerEntryRow addEntry(long userId, String fund, String kind, LocalDate date, BigDecimal amount,
                                   String note) {
        LocalDate started = repo.startedOn(userId)
                .orElseThrow(() -> error(HttpStatus.CONFLICT, "LEDGER_NOT_STARTED"));
        Set<String> known = new LinkedHashSet<>(currentFunds(baseTargets(userId)));
        known.addAll(repo.balances(userId).keySet());
        if (!known.contains(fund)) {
            throw error(HttpStatus.BAD_REQUEST, "UNKNOWN_FUND");
        }
        if (date.isAfter(today())) {
            throw error(HttpStatus.BAD_REQUEST, "DATE_IN_FUTURE");
        }
        if (date.isBefore(started)) {
            throw error(HttpStatus.BAD_REQUEST, "DATE_BEFORE_START");
        }
        BigDecimal signed = switch (kind) {
            case "DEPOSIT" -> positive(amount);
            case "WITHDRAWAL" -> positive(amount).negate();
            case "CORRECTION" -> {
                if (amount.signum() == 0) {
                    throw error(HttpStatus.BAD_REQUEST, "AMOUNT_ZERO");
                }
                yield amount;
            }
            default -> throw error(HttpStatus.BAD_REQUEST, "UNKNOWN_KIND");
        };
        BigDecimal balance = repo.balance(userId, fund).orElse(BigDecimal.ZERO);
        if (balance.add(signed).signum() < 0) {
            throw error(HttpStatus.UNPROCESSABLE_ENTITY, "NEGATIVE_BALANCE");
        }
        long id = repo.insert(userId, fund, kind, date, signed, blankToNull(note), false);
        return repo.find(userId, id).orElseThrow();
    }

    public void deleteEntry(long userId, long id) {
        LedgerEntryRow e = repo.find(userId, id).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "NOT_FOUND"));
        if (!List.of("DEPOSIT", "WITHDRAWAL", "CORRECTION").contains(e.kind())) {
            throw error(HttpStatus.BAD_REQUEST, "ENTRY_NOT_DELETABLE");
        }
        BigDecimal after = repo.balance(userId, e.fund()).orElse(BigDecimal.ZERO).subtract(e.amount());
        if (after.signum() < 0) {
            throw error(HttpStatus.UNPROCESSABLE_ENTITY, "NEGATIVE_BALANCE");
        }
        repo.delete(userId, id);
    }

    /** Sets the emergency fund to a new balance by booking the difference as a correction. */
    public void setEmergencyBalance(long userId, BigDecimal newBalance) {
        if (repo.startedOn(userId).isEmpty()) {
            throw error(HttpStatus.CONFLICT, "LEDGER_NOT_STARTED");
        }
        if (newBalance.signum() < 0) {
            throw error(HttpStatus.BAD_REQUEST, "NEGATIVE_BALANCE");
        }
        String fund = baseTargets(userId).stream().filter(TargetRow::emergencyFund).map(TargetRow::name).findFirst()
                .orElseThrow(() -> error(HttpStatus.UNPROCESSABLE_ENTITY, "NO_EMERGENCY_FUND"));
        BigDecimal delta = newBalance.subtract(repo.balance(userId, fund).orElse(BigDecimal.ZERO));
        if (delta.signum() != 0) {
            repo.insert(userId, fund, "CORRECTION", today(), delta, null, false);
        }
    }

    // ---- booking ----

    /**
     * Books every finished month-end that is not booked yet, in order, with the base budget as it is now.
     * Months booked after their month-end are marked as caught up. Returns an error code if the base budget
     * cannot be calculated right now (nothing is booked then; the next call tries again).
     */
    public Optional<String> catchUp(long userId) {
        Optional<LocalDate> started = repo.startedOn(userId);
        Optional<ScenarioRow> base = scenarios.findBase(userId);
        if (started.isEmpty() || base.isEmpty()) {
            return Optional.empty();
        }
        LocalDate today = today();
        List<TargetRow> targets = scenarios.targets(base.get().id());
        YearMonth month = YearMonth.from(started.get());
        for (int n = 0; n < MAX_CATCH_UP_MONTHS; n++, month = month.plusMonths(1)) {
            LocalDate end = month.atEndOfMonth();
            if (end.isAfter(today)) {
                break;
            }
            if (repo.monthBooked(userId, end)) {
                continue;
            }
            Calculation calc;
            try {
                calc = calculation.calculate(userId, base.get().id());
            } catch (ResponseStatusException e) {
                return Optional.of(e.getReason() == null ? "CALCULATION_FAILED" : e.getReason());
            } catch (IllegalArgumentException e) {
                return Optional.of("CALCULATION_FAILED");
            }
            boolean caughtUp = today.isAfter(end);
            for (TargetRow t : targets) {
                BigDecimal amount = calc.result().allocations().containsKey(t.name())
                        ? calc.result().allocations().get(t.name()) : calc.result().primaryAmounts().get(t.name());
                repo.insertMonthly(userId, t.name(), end, money(amount), caughtUp);
            }
        }
        return Optional.empty();
    }

    public List<Long> usersWithLedger() {
        return repo.usersWithLedger();
    }

    // ---- charts ----

    /** History (month-end balances so far) and a projection with the monthly split of the given scenario. */
    public Chart chart(long userId, long scenarioId, Horizon horizon) {
        Optional<LocalDate> started = repo.startedOn(userId);
        List<HistoryPoint> history = started.map(s -> history(userId, s)).orElse(List.of());

        LocalDate today = today();
        YearMonth now = YearMonth.from(today);
        YearMonth first = now.atEndOfMonth().isAfter(today) ? now : now.plusMonths(1);
        YearMonth last = switch (horizon) {
            case THIS_YEAR -> YearMonth.of(today.getYear(), 12);
            case NEXT_YEAR -> YearMonth.of(today.getYear() + 1, 12);
            case FIVE_YEARS -> now.plusYears(5);
        };
        int months = (int) Math.max(0, ChronoUnit.MONTHS.between(first, last) + 1);

        List<ProjectionPoint> projection = new ArrayList<>();
        String error = null;
        BigDecimal emergencyTarget = null;
        String emergencyFund = null;
        Set<String> funds = new LinkedHashSet<>();
        try {
            Projection p = calculation.project(userId, scenarioId, first, months);
            funds.addAll(p.start().keySet());
            emergencyTarget = p.emergencyTarget();
            emergencyFund = p.emergencyFund();
            for (int k = 0; k < p.steps().size(); k++) {
                projection.add(new ProjectionPoint(first.plusMonths(k).toString(), p.steps().get(k)));
            }
        } catch (ResponseStatusException e) {
            error = e.getReason() == null ? "CALCULATION_FAILED" : e.getReason();
        } catch (IllegalArgumentException e) {
            error = "CALCULATION_FAILED";
        }
        history.forEach(h -> funds.addAll(h.balances().keySet()));
        return new Chart(started.isPresent(), started.orElse(null), new ArrayList<>(funds), history, projection,
                emergencyTarget, emergencyFund, error);
    }

    /** Month-end balance of every fund from the starting month to the current month (which is partial). */
    private List<HistoryPoint> history(long userId, LocalDate started) {
        List<LedgerEntryRow> entries = repo.entries(userId);
        Set<String> funds = new LinkedHashSet<>();
        entries.forEach(e -> funds.add(e.fund()));
        LocalDate today = today();
        List<HistoryPoint> points = new ArrayList<>();
        for (YearMonth m = YearMonth.from(started); !m.isAfter(YearMonth.from(today)); m = m.plusMonths(1)) {
            LocalDate end = m.atEndOfMonth();
            LocalDate upTo = end.isAfter(today) ? today : end;
            Map<String, BigDecimal> balances = new LinkedHashMap<>();
            for (String f : funds) {
                balances.put(f, BigDecimal.ZERO);
            }
            for (LedgerEntryRow e : entries) {
                if (!e.entryDate().isAfter(upTo)) {
                    balances.merge(e.fund(), e.amount(), BigDecimal::add);
                }
            }
            points.add(new HistoryPoint(m.toString(), end.isAfter(today), balances));
        }
        return points;
    }

    // ---- helpers ----

    private List<TargetRow> baseTargets(long userId) {
        return scenarios.findBase(userId).map(b -> scenarios.targets(b.id())).orElse(List.of());
    }

    /** Funds of the base budget: its savings positions (primary ones first). */
    private static List<String> currentFunds(List<TargetRow> baseTargets) {
        return new ArrayList<>(baseTargets.stream().map(TargetRow::name).toList());
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private static BigDecimal money(BigDecimal v) {
        return (v == null ? BigDecimal.ZERO : v).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static BigDecimal positive(BigDecimal amount) {
        if (amount.signum() <= 0) {
            throw error(HttpStatus.BAD_REQUEST, "AMOUNT_NOT_POSITIVE");
        }
        return amount;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static ResponseStatusException error(HttpStatus status, String code) {
        return new ResponseStatusException(status, code);
    }
}
