package ch.personalbudget.service;

import ch.personalbudget.calc.BudgetCalculator;
import ch.personalbudget.calc.Model;
import ch.personalbudget.calc.Model.AmountKind;
import ch.personalbudget.calc.Model.Group;
import ch.personalbudget.calc.Model.Interval;
import ch.personalbudget.calc.Model.Item;
import ch.personalbudget.calc.Model.Params;
import ch.personalbudget.calc.Model.Salary;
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
import ch.personalbudget.data.Rows.TaxRowEntry;
import ch.personalbudget.data.Rows.YearSettingsRow;
import ch.personalbudget.data.ScenarioRepo;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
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

    private record Input(ScenarioRow scenario, List<YearSettingsRow> salaryRows, TaxTable table, List<Group> groups,
                         List<Group> plainGroups, List<CreditService.CreditView> credits) {
    }

    private final ScenarioRepo scenarios;
    private final PeopleRepo people;
    private final CreditService credits;
    private final LedgerRepo ledger;

    public CalculationService(ScenarioRepo scenarios, PeopleRepo people, CreditService credits, LedgerRepo ledger) {
        this.scenarios = scenarios;
        this.people = people;
        this.credits = credits;
        this.ledger = ledger;
    }

    /** Identifies the tax inputs a table was made for. A scenario with kids gets its own table. */
    public static String profileHash(ScenarioRow s) {
        String text = String.join("|", s.taxCivilStatus(), s.taxDenomination(), String.valueOf(s.taxChildren()),
                plain(s.taxPartnerIncome()), plain(s.taxWealth()));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String plain(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    public Calculation calculate(long userId, long scenarioId) {
        return calculate(userId, scenarioId, null);
    }

    /**
     * Same calculation with another monthly base gross ("what if"). Nothing is saved.
     * With grossOverride null the saved salary is used.
     */
    public Calculation calculate(long userId, long scenarioId, BigDecimal grossOverride) {
        return calculate(userId, scenarioId, grossOverride, null);
    }

    /**
     * With several jobs, grossOverride replaces the gross of the job of {@code overrideEmployerId}
     * (null = the main job of the scenario). The other jobs stay as saved.
     */
    public Calculation calculate(long userId, long scenarioId, BigDecimal grossOverride, Long overrideEmployerId) {
        Input in = load(userId, scenarioId);
        ScenarioRow s = in.scenario();

        long overridden = overrideEmployerId != null ? overrideEmployerId : in.salaryRows().get(0).employerId();
        if (grossOverride != null && in.salaryRows().stream().noneMatch(y -> y.employerId() == overridden)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_JOB");
        }
        List<Salary> salaries = new ArrayList<>();
        for (YearSettingsRow y : in.salaryRows()) {
            Salary salary = salary(y);
            if (grossOverride != null && y.employerId() == overridden) {
                salary = new Salary(grossOverride, salary.hasThirteenthSalary(), salary.ahvRate(), salary.alvRate(),
                        salary.nbuRate(), salary.pkMonthly());
            }
            salaries.add(salary);
        }
        Params params = new Params(s.homeofficeDays(), s.holidayWeeks(), s.savingsThreshold());
        List<TargetRow> targetRows = scenarios.targets(s.id());
        List<SavingsTarget> targets = targetRows.stream()
                .map(t -> new SavingsTarget(t.name(), t.share(), t.emergencyFund())).toList();
        EmergencyBalance emergency = emergencyBalance(s, targetRows);
        SavingsPlan plan = new SavingsPlan(s.pillar3aYearly(), s.emergencyMonths(), emergency.amount(), targets);

        BudgetCalculator.Result r = BudgetCalculator.calculate(salaries, in.table(), in.groups(), params, plan);

        List<String> warnings = new ArrayList<>();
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
        List<Salary> salaries = in.salaryRows().stream().map(CalculationService::salary).toList();
        Params params = new Params(s.homeofficeDays(), s.holidayWeeks(), s.savingsThreshold());
        List<TargetRow> targetRows = scenarios.targets(s.id());
        List<SavingsTarget> targets = targetRows.stream()
                .map(t -> new SavingsTarget(t.name(), t.share(), t.emergencyFund())).toList();
        String emergencyName = targetRows.stream().filter(TargetRow::emergencyFund).map(TargetRow::name)
                .findFirst().orElse(null);

        Map<String, BigDecimal> balance = new LinkedHashMap<>();
        for (TargetRow t : targetRows) {
            balance.put(t.name(), ledger.balance(userId, t.name()).orElse(BigDecimal.ZERO));
        }
        if (emergencyName != null && ledger.balance(userId, emergencyName).isEmpty()) {
            balance.put(emergencyName, s.emergencyBalance());
        }
        balance.put(PILLAR_3A, ledger.balance(userId, PILLAR_3A).orElse(BigDecimal.ZERO));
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
            BudgetCalculator.Result r = BudgetCalculator.calculate(salaries, in.table(), groups, params,
                    new SavingsPlan(s.pillar3aYearly(), s.emergencyMonths(), emergency, targets));
            target = r.emergencyTarget();
            r.allocations().forEach((name, amount) -> balance.merge(name, amount, BigDecimal::add));
            balance.merge(PILLAR_3A, r.pillar3aMonthly(), BigDecimal::add);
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
        if (in.salaryRows().size() > 1) {
            // the solver works for one job; with several jobs it is unclear which one should carry the difference
            throw unprocessable("REQUIRED_GROSS_SINGLE_JOB");
        }
        YearSettingsRow y = in.salaryRows().get(0);
        BigDecimal wanted = target;
        if (wanted == null) {
            BudgetCalculator.Result r = calculate(userId, scenarioId).result();
            wanted = RequiredGrossCalculator.targetFromCosts(r.costsTotal());
        }
        BigDecimal rate = y.ahvRate().add(y.alvRate()).add(y.nbuRate());
        var solved = RequiredGrossCalculator.solve(wanted, y.pkMonthly(), rate, s.safetyMargin(), in.table());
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
        List<YearSettingsRow> salaryRows = new ArrayList<>();
        salaryRows.add(people.findYearSettings(s.employerId(), s.year())
                .orElseThrow(() -> unprocessable("NO_SALARY_SETTINGS")));
        for (Long extra : scenarios.extraEmployers(s.id())) {
            salaryRows.add(people.findYearSettings(extra, s.year())
                    .orElseThrow(() -> unprocessable("NO_SALARY_SETTINGS")));
        }
        if (s.municipalityId() == null) {
            throw unprocessable("NO_MUNICIPALITY");
        }
        List<TaxRowEntry> rows = people.taxRows(userId, s.municipalityId(), s.year(), profileHash(s));
        if (rows.isEmpty()) {
            throw unprocessable("NO_TAX_TABLE");
        }
        TaxTable table = new TaxTable(rows.stream().map(r -> new TaxRow(r.income(), r.tax())).toList());

        List<Group> groups = scenarios.groups(s.id()).stream().map(g -> new Group(g.name(), g.active(),
                scenarios.items(g.id()).stream().map(CalculationService::toItem).toList())).toList();
        List<CreditService.CreditView> creditViews = credits.views(s.id());
        return new Input(s, salaryRows, table, withCredits(groups, creditViews, CreditService.CreditView::countsNow), groups,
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

    private static Salary salary(YearSettingsRow y) {
        return new Salary(y.baseGrossMonthly(), y.hasThirteenthSalary(), y.ahvRate(), y.alvRate(), y.nbuRate(),
                y.pkMonthly());
    }

    private static Item toItem(ItemRow i) {
        return new Model.Item(i.name(), i.amount(), new Interval(i.timesPerYear()), AmountKind.valueOf(i.kind()),
                i.sharedBy(), i.active(), i.essential());
    }

    /** 422 with a machine-readable code that the frontend translates. */
    private static ResponseStatusException unprocessable(String code) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, code);
    }
}
