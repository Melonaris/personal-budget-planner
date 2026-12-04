package ch.personalbudget.service;

import ch.personalbudget.calc.BudgetCalculator;
import ch.personalbudget.calc.Model;
import ch.personalbudget.calc.Model.AmountKind;
import ch.personalbudget.calc.Model.Group;
import ch.personalbudget.calc.Model.Interval;
import ch.personalbudget.calc.Model.Item;
import ch.personalbudget.calc.Model.Params;
import ch.personalbudget.calc.Model.Salary;
import ch.personalbudget.calc.Model.Rule;
import ch.personalbudget.calc.Model.SavingsPlan;
import ch.personalbudget.calc.Model.SavingsTarget;
import ch.personalbudget.calc.Model.TaxRow;
import ch.personalbudget.calc.Model.TaxTable;
import ch.personalbudget.calc.Money;
import ch.personalbudget.calc.RequiredGrossCalculator;
import ch.personalbudget.data.LedgerRepo;
import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.TargetRow;
import ch.personalbudget.data.Rows.GroupRow;
import ch.personalbudget.data.Rows.ItemRow;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.DeductionRow;
import ch.personalbudget.data.Rows.EmployerRow;
import ch.personalbudget.data.Rows.TaxRowEntry;
import ch.personalbudget.data.SalaryChangeRepo;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.tax.TaxProfile;
import ch.personalbudget.tax.TaxProfileService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Loads a scenario from the database, runs the calculation engine and returns the result. */
@Service
public class CalculationService {

    /** The API shows 4 decimals; the engine itself calculates with 34 digits. */
    private static final int API_SCALE = 4;

    /** Fund key of the pillar 3a in the savings ledger. */
    public static final String PILLAR_3A = "PILLAR3A";

    /** Warning: the tax comes from an earlier table of the same municipality and household. Followed by ":year". */
    public static final String TAX_ESTIMATED = "TAX_ESTIMATED";

    /** Name of the automatic cost group that holds the credit payments. */
    public static final String CREDIT_GROUP = "Darlehen";

    /**
     * emergencyBalance is the balance the calculation used: the ledger balance of the emergency fund if the
     * savings ledger has one, else the value saved on the scenario. emergencyFromLedger tells which.
     */
    public record Calculation(BudgetCalculator.Result result, List<String> warnings,
                              Map<Long, BigDecimal> itemMonthly, BigDecimal emergencyBalance,
                              boolean emergencyFromLedger) {
    }

    /** Balances after each future month-end. Keys are fund names; the pillar 3a uses {@link #PILLAR_3A}. */
    public record Projection(Map<String, BigDecimal> start, List<Map<String, BigDecimal>> steps,
                             BigDecimal emergencyTarget, String emergencyFund) {
    }

    private record EmergencyBalance(BigDecimal amount, boolean fromLedger) {
    }

    public record RequiredGross(BigDecimal targetDisposable, RequiredGrossCalculator.Result result) {
    }

    /** estimatedFrom is the year of the table that stands in for a missing one, else null. */
    private record Input(ScenarioRow scenario, Salary salary, TaxTable table, Integer estimatedFrom,
                         List<Group> groups, List<Group> plainGroups, List<CreditService.CreditView> credits) {
    }

    private final ScenarioRepo scenarios;
    private final PeopleRepo people;
    private final CreditService credits;
    private final LedgerRepo ledger;
    private final TaxProfileService taxProfiles;
    private final SalaryChangeRepo salaryChanges;
    private final Clock clock;

    public CalculationService(ScenarioRepo scenarios, PeopleRepo people, CreditService credits, LedgerRepo ledger,
                              TaxProfileService taxProfiles, SalaryChangeRepo salaryChanges, Clock clock) {
        this.salaryChanges = salaryChanges;
        this.clock = clock;
        this.taxProfiles = taxProfiles;
        this.scenarios = scenarios;
        this.people = people;
        this.credits = credits;
        this.ledger = ledger;
    }

    public Calculation calculate(long userId, long scenarioId) {
        return calculate(userId, scenarioId, null);
    }

    /**
     * Same calculation with another monthly base gross ("what if"). Nothing is saved.
     * With grossOverride null the saved salary is used.
     */
    public Calculation calculate(long userId, long scenarioId, BigDecimal grossOverride) {
        Input in = load(userId, scenarioId);
        ScenarioRow s = in.scenario();

        Salary salary = in.salary();
        if (grossOverride != null) {
            salary = new Salary(grossOverride, salary.hasThirteenthSalary(), salary.ahvRate(), salary.alvRate(),
                    salary.nbuRate(), salary.pkMonthly());
        }
        Params params = new Params(s.homeofficeDays(), s.holidayWeeks(), s.savingsThreshold());
        List<TargetRow> targetRows = scenarios.targets(s.id());
        List<SavingsTarget> targets = targetRows.stream()
                .map(t -> toTarget(t, ledger.balance(s.userId(), t.name()).orElse(orZero(t.startBalance())))).toList();
        EmergencyBalance emergency = emergencyBalance(s, targetRows);
        SavingsPlan plan = new SavingsPlan(BigDecimal.ZERO, s.emergencyMonths(), emergency.amount(), targets);

        BudgetCalculator.Result r = BudgetCalculator.calculate(salary, in.table(), in.groups(), params, plan);

        List<String> warnings = new ArrayList<>();
        if (in.estimatedFrom() != null) {
            warnings.add(TAX_ESTIMATED + ":" + in.estimatedFrom()); // the frontend shows the year
        }
        if (r.taxAboveTable()) {
            warnings.add("TAX_ABOVE_TABLE");
        }
        if (r.shortfall()) {
            warnings.add("SHORTFALL");
        }
        if (r.lowSavings()) {
            warnings.add("LOW_SAVINGS");
        }
        // monthly amount of every single item, so the UI never has to repeat the formulas
        Map<Long, BigDecimal> itemMonthly = new LinkedHashMap<>();
        for (GroupRow g : scenarios.groups(s.id())) {
            for (ItemRow i : scenarios.items(g.id())) {
                itemMonthly.put(i.id(), Money.round(BudgetCalculator.monthlyAmount(toItem(i), params), API_SCALE));
            }
        }
        return new Calculation(r.rounded(API_SCALE), warnings, itemMonthly, Money.round(emergency.amount(), API_SCALE),
                emergency.fromLedger());
    }

    private static BigDecimal orZero(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static SavingsTarget toTarget(TargetRow t, BigDecimal balance) {
        return new SavingsTarget(t.name(), t.share(), t.emergencyFund(), Rule.valueOf(t.kind()),
                orZero(t.amount()), t.timesPerYear(), t.limitAmount(), t.limitMonths(), balance);
    }

    /** The ledger is the source of the emergency balance as soon as it holds entries for that fund. */
    private EmergencyBalance emergencyBalance(ScenarioRow s, List<TargetRow> targets) {
        return targets.stream().filter(TargetRow::emergencyFund).findFirst()
                .flatMap(t -> ledger.balance(s.userId(), t.name()))
                .map(b -> new EmergencyBalance(b, true))
                .orElseGet(() -> new EmergencyBalance(s.emergencyBalance(), false));
    }

    /**
     * Forecast of the savings balances at the next month-ends: the monthly split of the scenario is applied
     * again and again, and once the emergency fund is full its share flows to the others (as in the budget).
     * Starts from the ledger balances; funds without ledger entries start at 0. The first step is the
     * month-end of {@code first}.
     */
    public Projection project(long userId, long scenarioId, java.time.YearMonth first, int months) {
        Input in = load(userId, scenarioId);
        ScenarioRow s = in.scenario();
        Salary salary = in.salary();
        Params params = new Params(s.homeofficeDays(), s.holidayWeeks(), s.savingsThreshold());
        List<TargetRow> targetRows = scenarios.targets(s.id());
        String emergencyName = targetRows.stream().filter(TargetRow::emergencyFund).map(TargetRow::name)
                .findFirst().orElse(null);

        Map<String, BigDecimal> balance = new LinkedHashMap<>();
        for (TargetRow t : targetRows) {
            balance.put(t.name(), ledger.balance(userId, t.name()).orElse(BigDecimal.ZERO));
        }
        if (emergencyName != null && ledger.balance(userId, emergencyName).isEmpty()) {
            balance.put(emergencyName, s.emergencyBalance());
        }
        Map<String, BigDecimal> start = new LinkedHashMap<>();
        balance.forEach((k, v) -> start.put(k, Money.round(v, 2)));

        BigDecimal target = null;
        List<Map<String, BigDecimal>> steps = new ArrayList<>();
        for (int m = 0; m < months; m++) {
            BigDecimal emergency = emergencyName == null ? BigDecimal.ZERO : balance.get(emergencyName);
            // credits count from the month their repayment starts, so look at the date of the projected month
            java.time.LocalDate monthEnd = first.plusMonths(m).atEndOfMonth();
            List<Group> groups = withCredits(in.plainGroups(), in.credits(),
                    v -> CreditService.countsOn(v.credit(), monthEnd));
            final Map<String, BigDecimal> now = balance;
            List<SavingsTarget> targets = targetRows.stream().map(t -> toTarget(t, now.get(t.name()))).toList();
            BudgetCalculator.Result r = BudgetCalculator.calculate(salary, in.table(), groups, params,
                    new SavingsPlan(BigDecimal.ZERO, s.emergencyMonths(), emergency, targets));
            target = r.emergencyTarget();
            r.allocations().forEach((name, amount) -> balance.merge(name, amount, BigDecimal::add));
            r.primaryAmounts().forEach((name, amount) -> balance.merge(name, amount, BigDecimal::add));
            Map<String, BigDecimal> step = new LinkedHashMap<>();
            balance.forEach((k, v) -> step.put(k, Money.round(v, 2)));
            steps.add(step);
        }
        return new Projection(start, steps, target == null ? null : Money.round(target, 2), emergencyName);
    }

    /** Required gross for a wanted disposable income; without a target, costs are 80 % of it (MIN Budget). */
    public RequiredGross requiredGross(long userId, long scenarioId, BigDecimal target) {
        Input in = load(userId, scenarioId);
        ScenarioRow s = in.scenario();
        Salary salary = in.salary();
        BigDecimal wanted = target;
        if (wanted == null) {
            BudgetCalculator.Result r = calculate(userId, scenarioId).result();
            wanted = RequiredGrossCalculator.targetFromCosts(r.costsTotal());
        }
        BigDecimal rate = salary.ahvRate().add(salary.alvRate()).add(salary.nbuRate());
        var solved = RequiredGrossCalculator.solve(wanted, salary.pkMonthly(), rate, s.safetyMargin(), in.table());
        return new RequiredGross(Money.round(wanted, API_SCALE),
                new RequiredGrossCalculator.Result(Money.round(solved.grossMonthly(), API_SCALE),
                        Money.round(solved.grossYearly(), API_SCALE), Money.round(solved.taxYearly(), API_SCALE),
                        solved.settled()));
    }

    private Input load(long userId, long scenarioId) {
        ScenarioRow s = scenarios.find(userId, scenarioId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Szenario nicht gefunden"));
        if (s.employerId() == null) {
            throw unprocessable("NO_EMPLOYER");
        }
        Salary salary = salaryOf(userId, s);
        if (s.municipalityId() == null) {
            throw unprocessable("NO_MUNICIPALITY");
        }
        TaxProfile profile = taxProfiles.profile(s);
        List<TaxRowEntry> rows = people.taxRows(userId, s.municipalityId(), s.year(), profile.hash());
        Integer estimatedFrom = null;
        if (rows.isEmpty()) {
            // not fetched yet: use the latest complete table of this municipality and household, marked as estimate
            var estimate = people.estimateTable(userId, s.municipalityId(), profile.householdHash());
            if (estimate.isEmpty()) {
                throw unprocessable("NO_TAX_TABLE");
            }
            rows = people.taxRowsOf(estimate.get().id());
            estimatedFrom = estimate.get().year();
        }
        TaxTable table = new TaxTable(rows.stream().map(r -> new TaxRow(r.income(), r.tax())).toList());

        List<Group> groups = scenarios.groups(s.id()).stream().map(g -> new Group(g.name(), g.active(),
                scenarios.items(g.id()).stream().map(CalculationService::toItem).toList(),
                "SAVINGS".equals(g.kind()))).toList();
        List<CreditService.CreditView> creditViews = credits.views(s.id());
        return new Input(s, salary, table, estimatedFrom, withCredits(groups, creditViews, CreditService.CreditView::countsNow), groups,
                creditViews);
    }

    /**
     * Credits that count today become one extra group with one fixed monthly item per credit
     * (the payment is due on the last day of each month).
     */
    static List<Group> withCredits(List<Group> groups, List<CreditService.CreditView> views,
                                   java.util.function.Predicate<CreditService.CreditView> counts) {
        List<Item> items = views.stream()
                .filter(v -> counts.test(v) && v.summary().monthlyPayment().signum() > 0)
                .map(v -> new Item(v.credit().name(), v.summary().monthlyPayment(), Interval.MONTHLY,
                        AmountKind.FIXED, 1, true, v.credit().essential()))
                .toList();
        if (items.isEmpty()) {
            return groups;
        }
        String name = groups.stream().anyMatch(g -> g.name().equals(CREDIT_GROUP)) ? CREDIT_GROUP + " (Kredite)" : CREDIT_GROUP;
        List<Group> all = new ArrayList<>(groups);
        all.add(new Group(name, true, items));
        return all;
    }

    /**
     * Salary and deductions of the scenario's employer on the reference day of the scenario year (see
     * {@link SalaryTimeline#referenceDay}): the start salary plus every raise or cut in effect.
     */
    private Salary salaryOf(long userId, ScenarioRow s) {
        EmployerRow employer = people.findEmployer(userId, s.employerId())
                .orElseThrow(() -> unprocessable("NO_EMPLOYER"));
        LocalDate day = SalaryTimeline.referenceDay(s.year(), LocalDate.now(clock));
        BigDecimal gross = SalaryTimeline.grossOn(employer, salaryChanges.forEmployer(employer.id()), day);
        DeductionRow d = SalaryTimeline.deductionOn(people.deductions(employer.id()), day)
                .orElseThrow(() -> unprocessable("NO_SALARY_SETTINGS"));
        if (gross.signum() <= 0) {
            throw unprocessable("NO_SALARY_SETTINGS");
        }
        return new Salary(gross, employer.hasThirteenthSalary(), d.ahvRate(), d.alvRate(), d.nbuRate(),
                d.pkMonthly());
    }

    private static Item toItem(ItemRow i) {
        return new Model.Item(i.name(), i.amount(), new Interval(i.timesPerYear()), AmountKind.valueOf(i.kind()),
                i.sharedBy(), i.active(), i.essential(),
                i.savingsSlot() == null ? null : Model.Slot.valueOf(i.savingsSlot()), i.free());
    }

    /** 422 with a machine-readable code that the frontend translates. */
    private static ResponseStatusException unprocessable(String code) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, code);
    }
}
