package ch.personalbudget.service;

import ch.personalbudget.calc.BudgetCalculator;
import ch.personalbudget.calc.Formulas;
import ch.personalbudget.calc.Formulas.Block;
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
import ch.personalbudget.calc.ShareTarget;
import ch.personalbudget.data.LedgerRepo;
import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.TargetRow;
import ch.personalbudget.data.Rows.GroupRow;
import ch.personalbudget.data.Rows.ItemRow;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.ShareTargetRow;
import ch.personalbudget.data.Rows.DeductionRow;
import ch.personalbudget.data.Rows.EmployerRow;
import ch.personalbudget.data.Rows.TaxRowEntry;
import ch.personalbudget.data.Rows.WealthRowEntry;
import ch.personalbudget.data.SalaryChangeRepo;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.service.CreditService.BudgetCredit;
import ch.personalbudget.calc.WealthTaxTable;
import ch.personalbudget.tax.TaxProfile;
import ch.personalbudget.tax.WealthService;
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
import java.util.function.Predicate;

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
    public static final String CREDIT_GROUP = "Kredite";

    /**
     * emergencyBalance is the balance the calculation used: the ledger balance of the emergency fund if the
     * savings ledger has one, else the value saved on the scenario. emergencyFromLedger tells which.
     * creditsTotal is the sum of the credit payments that count today.
     * wealthTaxYearly is the part of the yearly tax that is wealth tax (the rest is income tax); null without tax.
     * formulaResults: the result of every position whose amount is a formula (before "shared by"), formulaProblems:
     * why one of them counts 0 (the codes of {@link Formulas}).
     * savingsTarget: the check of the Sparen group's target (null without one); groupTargets and itemTargets: the
     * checks of the other targets by group and position id, only of those that are counted.
     */
    public record Calculation(BudgetCalculator.Result result, List<String> warnings,
                              Map<Long, BigDecimal> itemMonthly, BigDecimal emergencyBalance,
                              boolean emergencyFromLedger, BigDecimal creditsTotal, BigDecimal wealthTaxYearly,
                              Map<Long, BigDecimal> formulaResults, Map<Long, String> formulaProblems,
                              ShareTarget.Check savingsTarget, Map<Long, ShareTarget.Check> groupTargets,
                              Map<Long, ShareTarget.Check> itemTargets) {
    }

    /** The checks of all target shares of one calculation. */
    private record TargetChecks(ShareTarget.Check savings, Map<Long, ShareTarget.Check> groups,
                                Map<Long, ShareTarget.Check> items) {
    }

    /** Warning: at least one formula counts 0 (see formulaProblems). */
    public static final String FORMULA_PROBLEMS = "FORMULA_PROBLEMS";

    /**
     * Warning: the wealth tax is not a value of the wealth table, because the wealth is above its last step. Followed
     * by ":" and the highest wealth of the table.
     */
    public static final String WEALTH_TAX_CALCULATED = "WEALTH_TAX_CALCULATED";

    /** Warning: there is no wealth table yet, so the tax is the income tax alone. */
    public static final String WEALTH_TAX_MISSING = "WEALTH_TAX_MISSING";

    /**
     * Balances after each future month-end. Keys are fund names; the pillar 3a uses {@link #PILLAR_3A}.
     * warnings are about the tax of the projected months (the wealth tax codes above); the calculated one is followed
     * by the highest wealth of the table and the first month in which it was needed.
     */
    public record Projection(Map<String, BigDecimal> start, List<Map<String, BigDecimal>> steps,
                             BigDecimal emergencyTarget, String emergencyFund, List<String> warnings) {
    }

    private record EmergencyBalance(BigDecimal amount, boolean fromLedger) {
    }

    /** estimatedFrom is the year of the table that stands in for a missing one, else null. */
    private record Input(ScenarioRow scenario, Salary salary, TaxTable table, Integer estimatedFrom,
                         WealthTaxTable wealthTable, List<Block> blocks, List<BudgetCredit> credits,
                         boolean withTax) {
    }

    private final ScenarioRepo scenarios;
    private final PeopleRepo people;
    private final CreditService credits;
    private final LedgerRepo ledger;
    private final TaxProfileService taxProfiles;
    private final WealthService wealthService;
    private final SalaryChangeRepo salaryChanges;
    private final Clock clock;
    private final FormulaService formulas;

    public CalculationService(ScenarioRepo scenarios, PeopleRepo people, CreditService credits, LedgerRepo ledger,
                              TaxProfileService taxProfiles, WealthService wealthService, SalaryChangeRepo salaryChanges,
                              Clock clock, FormulaService formulas) {
        this.formulas = formulas;
        this.wealthService = wealthService;
        this.salaryChanges = salaryChanges;
        this.clock = clock;
        this.taxProfiles = taxProfiles;
        this.scenarios = scenarios;
        this.people = people;
        this.credits = credits;
        this.ledger = ledger;
    }

    public Calculation calculate(long scenarioId) {
        return calculate(load(scenarioId, true));
    }

    /** Everything that does not depend on the tax, for as long as the tax table (or municipality) is missing. */
    public Calculation calculateWithoutTax(long scenarioId) {
        Calculation c = calculate(load(scenarioId, false));
        List<String> warnings = c.warnings().contains(FORMULA_PROBLEMS) ? List.of(FORMULA_PROBLEMS) : List.of();
        return new Calculation(c.result().withoutTax(), warnings, c.itemMonthly(), c.emergencyBalance(),
                c.emergencyFromLedger(), c.creditsTotal(), null, c.formulaResults(), c.formulaProblems(),
                c.savingsTarget(), c.groupTargets(), c.itemTargets());
    }

    private Calculation calculate(Input in) {
        ScenarioRow s = in.scenario();

        Params params = new Params(s.homeofficeDays(), s.holidayWeeks());
        List<TargetRow> targetRows = scenarios.targets(s.id());
        List<SavingsTarget> targets = targetRows.stream()
                .map(t -> toTarget(t, ledger.balance(t.name()).orElse(orZero(t.startBalance())))).toList();
        EmergencyBalance emergency = emergencyBalance(s, targetRows);
        SavingsPlan plan = new SavingsPlan(BigDecimal.ZERO, s.emergencyMonths(), emergency.amount(), targets);

        // the tax is the income tax of the income table plus the wealth tax of the wealth at the end of last year
        WealthTax wealthTax = wealthTax(in, s.year(), wealthService.wealth(s.year(), s.taxWealth()).amount());
        TaxTable table = in.table().plus(wealthTax.tax());
        Formulas.Resolved resolved = resolve(in, table, params);
        List<Group> groups = withCredits(resolved.groups(), in.credits(), BudgetCredit::countsNow);
        BudgetCalculator.Result r = BudgetCalculator.calculate(in.salary(), table, groups, params, plan);

        List<String> warnings = new ArrayList<>();
        warnings.addAll(wealthTax.warnings());
        if (in.estimatedFrom() != null) {
            warnings.add(TAX_ESTIMATED + ":" + in.estimatedFrom()); // the frontend shows the year
        }
        if (r.taxAboveTable()) {
            warnings.add("TAX_ABOVE_TABLE");
        }
        if (r.shortfall()) {
            warnings.add("SHORTFALL");
        }
        if (!resolved.problems().isEmpty()) {
            warnings.add(FORMULA_PROBLEMS);
        }
        // monthly amount of every single item (formulas worked out), so the UI never has to repeat the formulas
        Map<Long, BigDecimal> itemMonthly = new LinkedHashMap<>();
        for (int g = 0; g < in.blocks().size(); g++) {
            List<Formulas.Position> positions = in.blocks().get(g).positions();
            List<Item> items = resolved.groups().get(g).items();
            for (int i = 0; i < positions.size(); i++) {
                itemMonthly.put(positions.get(i).id(),
                        Money.round(BudgetCalculator.monthlyAmount(items.get(i), params), API_SCALE));
            }
        }
        Map<Long, BigDecimal> formulaResults = new LinkedHashMap<>();
        resolved.results().forEach((id, v) -> formulaResults.put(id, Money.round(v, API_SCALE)));
        TargetChecks checks = checkTargets(in, resolved, r, params, targets);
        return new Calculation(r.rounded(API_SCALE), warnings, itemMonthly, Money.round(emergency.amount(), API_SCALE),
                emergency.fromLedger(), in.credits().stream().filter(BudgetCredit::countsNow)
                .map(c -> c.summary().monthlyPayment()).reduce(BigDecimal.ZERO, BigDecimal::add),
                Money.round(wealthTax.tax(), API_SCALE), formulaResults, resolved.problems(),
                checks.savings(), checks.groups(), checks.items());
    }

    /**
     * Checks every target share. The Sparen group is measured by the surplus and is always checked (also when it is
     * switched off or hidden, as the savings check always was); another group by the sum of its positions, a
     * position by its monthly amount, both only while they are counted. Without tax, net after taxes and the
     * surplus are not known yet.
     */
    private TargetChecks checkTargets(Input in, Formulas.Resolved resolved, BudgetCalculator.Result r,
                                      Params params, List<SavingsTarget> savingsTargets) {
        List<ShareTargetRow> rows = scenarios.shareTargets(in.scenario().id());
        Map<Long, ShareTargetRow> byGroup = new LinkedHashMap<>();
        Map<Long, ShareTargetRow> byItem = new LinkedHashMap<>();
        for (ShareTargetRow t : rows) {
            if (t.groupId() != null) {
                byGroup.put(t.groupId(), t);
            } else {
                byItem.put(t.itemId(), t);
            }
        }
        Map<ShareTarget.Base, BigDecimal> bases = new java.util.EnumMap<>(ShareTarget.Base.class);
        bases.put(ShareTarget.Base.GROSS, r.grossMonthly());
        bases.put(ShareTarget.Base.NET, r.net());
        bases.put(ShareTarget.Base.NET_AFTER_TAX, in.withTax() ? r.disposable() : null);
        bases.put(ShareTarget.Base.NECESSARY, necessarySum(r, savingsTargets));

        ShareTarget.Check savings = null;
        Map<Long, ShareTarget.Check> groups = new LinkedHashMap<>();
        Map<Long, ShareTarget.Check> items = new LinkedHashMap<>();
        for (int g = 0; g < in.blocks().size(); g++) {
            Block block = in.blocks().get(g);
            ShareTargetRow groupTarget = byGroup.get(block.id());
            if (block.savings()) {
                if (groupTarget != null) {
                    savings = check(groupTarget, in.withTax() ? r.surplus() : null, bases);
                }
                continue; // positions inside Sparen have no targets
            }
            if (!block.active()) {
                continue;
            }
            Group group = resolved.groups().get(g);
            if (groupTarget != null) {
                groups.put(block.id(), check(groupTarget, r.groupTotals().get(group.name()), bases));
            }
            for (int i = 0; i < block.positions().size(); i++) {
                ShareTargetRow itemTarget = byItem.get(block.positions().get(i).id());
                Item item = group.items().get(i);
                if (itemTarget != null && item.active()) {
                    items.put(block.positions().get(i).id(),
                            check(itemTarget, BudgetCalculator.monthlyAmount(item, params), bases));
                }
            }
        }
        return new TargetChecks(savings, groups, items);
    }

    private static ShareTarget.Check check(ShareTargetRow t, BigDecimal value, Map<ShareTarget.Base, BigDecimal> bases) {
        ShareTarget.Base base = ShareTarget.Base.valueOf(t.base());
        return ShareTarget.check(value, bases.get(base), t.percent(), base, ShareTarget.Mode.valueOf(t.mode()));
    }

    /**
     * The necessary sum: everything the "Notwendige" view lights up, so the positions and credits marked notwendig
     * and the Fixbetrag savings positions marked notwendig (at their planned amount).
     */
    private static BigDecimal necessarySum(BudgetCalculator.Result r, List<SavingsTarget> savingsTargets) {
        BigDecimal sum = r.essentialMonthly();
        for (SavingsTarget t : savingsTargets) {
            if (t.rule() == Rule.PRIMARY && t.essential()) {
                sum = sum.add(Money.ceilTo(t.monthly(), Money.RAPPEN));
            }
        }
        return sum;
    }

    /**
     * The budget with every formula worked out on the income of this tax table: formulas come after the tax and
     * before the costs. Without a tax netto_nach_steuern is unknown.
     */
    private static Formulas.Resolved resolve(Input in, TaxTable table, Params params) {
        return Formulas.resolve(in.blocks(), BudgetCalculator.income(in.salary(), table, in.withTax()), params);
    }

    private static BigDecimal orZero(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static SavingsTarget toTarget(TargetRow t, BigDecimal balance) {
        return new SavingsTarget(t.name(), t.share(), t.emergencyFund(), Rule.valueOf(t.kind()),
                orZero(t.amount()), t.timesPerYear(), t.limitAmount(), t.limitMonths(), balance,
                t.roundingSink(), t.essential());
    }

    /** The ledger is the source of the emergency balance as soon as it holds entries for that fund. */
    private EmergencyBalance emergencyBalance(ScenarioRow s, List<TargetRow> targets) {
        return targets.stream().filter(TargetRow::emergencyFund).findFirst()
                .flatMap(t -> ledger.balance(t.name()))
                .map(b -> new EmergencyBalance(b, true))
                .orElseGet(() -> new EmergencyBalance(s.emergencyBalance(), false));
    }

    /**
     * Forecast of the savings balances at the next month-ends: the monthly split of the scenario is applied
     * again and again, and once the emergency fund is full its share flows to the others (as in the budget).
     * Starts from the ledger balances; funds without ledger entries start at 0. The first step is the
     * month-end of {@code first}.
     */
    public Projection project(long scenarioId, java.time.YearMonth first, int months) {
        Input in = load(scenarioId, true);
        ScenarioRow s = in.scenario();
        Salary salary = in.salary();
        Params params = new Params(s.homeofficeDays(), s.holidayWeeks());
        List<TargetRow> targetRows = scenarios.targets(s.id());
        String emergencyName = targetRows.stream().filter(TargetRow::emergencyFund).map(TargetRow::name)
                .findFirst().orElse(null);

        Map<String, BigDecimal> balance = new LinkedHashMap<>();
        for (TargetRow t : targetRows) {
            balance.put(t.name(), ledger.balance(t.name()).orElse(BigDecimal.ZERO));
        }
        if (emergencyName != null && ledger.balance(emergencyName).isEmpty()) {
            balance.put(emergencyName, s.emergencyBalance());
        }
        Map<String, BigDecimal> start = new LinkedHashMap<>();
        balance.forEach((k, v) -> start.put(k, Money.round(v, 2)));

        BigDecimal target = null;
        List<Map<String, BigDecimal>> steps = new ArrayList<>();
        // wealth at 31 December of each projected year (without the pillar 3a and the PRIMARY positions)
        Map<Integer, BigDecimal> yearEnd = new LinkedHashMap<>();
        int thisYear = LocalDate.now(clock).getYear();
        WealthTax[] taxOfYear = new WealthTax[1];
        int taxYear = Integer.MIN_VALUE;
        List<String> warnings = new ArrayList<>();
        java.time.YearMonth calculatedFrom = null;
        for (int m = 0; m < months; m++) {
            java.time.YearMonth month = first.plusMonths(m);
            if (month.getYear() != taxYear) {
                taxYear = month.getYear();
                // this year's wealth is the real one; a later year's is what the projection holds at the end of December
                BigDecimal wealth = taxYear <= thisYear || !yearEnd.containsKey(taxYear - 1)
                        ? wealthService.wealth(taxYear, s.taxWealth()).amount() : yearEnd.get(taxYear - 1);
                taxOfYear[0] = wealthTax(in, taxYear, wealth);
                if (taxOfYear[0].missing() && !warnings.contains(WEALTH_TAX_MISSING)) {
                    warnings.add(WEALTH_TAX_MISSING);
                }
                if (taxOfYear[0].calculated() && calculatedFrom == null) {
                    calculatedFrom = month;
                }
            }
            BigDecimal emergency = emergencyName == null ? BigDecimal.ZERO : balance.get(emergencyName);
            // credits count from the month their repayment starts, so look at the date of the projected month
            java.time.LocalDate monthEnd = first.plusMonths(m).atEndOfMonth();
            // the wealth tax of the year changes netto_nach_steuern, so the formulas are worked out every month
            TaxTable table = in.table().plus(taxOfYear[0].tax());
            List<Group> groups = withCredits(resolve(in, table, params).groups(), in.credits(),
                    c -> CreditService.countsOn(c.credit(), c.active(), monthEnd));
            final Map<String, BigDecimal> now = balance;
            List<SavingsTarget> targets = targetRows.stream().map(t -> toTarget(t, now.get(t.name()))).toList();
            BudgetCalculator.Result r = BudgetCalculator.calculate(salary, table, groups,
                    params, new SavingsPlan(BigDecimal.ZERO, s.emergencyMonths(), emergency, targets));
            target = r.emergencyTarget();
            r.allocations().forEach((name, amount) -> balance.merge(name, amount, BigDecimal::add));
            r.primaryAmounts().forEach((name, amount) -> balance.merge(name, amount, BigDecimal::add));
            Map<String, BigDecimal> step = new LinkedHashMap<>();
            balance.forEach((k, v) -> step.put(k, Money.round(v, 2)));
            steps.add(step);
            if (month.getMonthValue() == 12) {
                yearEnd.put(month.getYear(), wealthOf(balance, targetRows));
            }
        }
        if (calculatedFrom != null && in.wealthTable() != null) {
            warnings.add(WEALTH_TAX_CALCULATED + ":" + in.wealthTable().highest().toBigInteger() + ":" + calculatedFrom);
        }
        return new Projection(start, steps, target == null ? null : Money.round(target, 2), emergencyName, warnings);
    }

    private Input load(long scenarioId, boolean withTax) {
        ScenarioRow s = scenarios.find(scenarioId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Szenario nicht gefunden"));
        if (s.employerId() == null) {
            throw unprocessable("NO_EMPLOYER");
        }
        Salary salary = salaryOf(s);
        // the placeholder has no tax: the caller drops everything that would come from it
        Tax tax = withTax ? taxOf(s)
                : new Tax(new TaxTable(List.of(new TaxRow(BigDecimal.ZERO, BigDecimal.ZERO))), null, null);

        List<BudgetCredit> budgetCredits = credits.ofScenario(s.id());
        return new Input(s, salary, tax.table(), tax.estimatedFrom(), tax.wealthTable(),
                formulas.budget(s.id()).blocks(), budgetCredits, withTax);
    }

    private record Tax(TaxTable table, Integer estimatedFrom, WealthTaxTable wealthTable) {
    }

    /** The wealth tax of a year, and what has to be said about it. */
    private record WealthTax(BigDecimal tax, boolean missing, boolean calculated, List<String> warnings) {
    }

    /**
     * The wealth tax at the given wealth (at the end of the year before): the table value of the next higher step,
     * continued with the slope of the last steps above the table. Wealth 0 needs no table.
     */
    private WealthTax wealthTax(Input in, int year, BigDecimal wealth) {
        if (wealth.signum() <= 0) {
            return new WealthTax(BigDecimal.ZERO, false, false, List.of());
        }
        if (in.wealthTable() == null) {
            return new WealthTax(BigDecimal.ZERO, true, false, List.of(WEALTH_TAX_MISSING));
        }
        WealthTaxTable.Lookup lookup = in.wealthTable().lookup(wealth);
        List<String> warnings = lookup.calculated()
                ? List.of(WEALTH_TAX_CALCULATED + ":" + in.wealthTable().highest().toBigInteger()) : List.<String>of();
        return new WealthTax(lookup.tax(), false, lookup.calculated(), warnings);
    }

    /** Wealth of a set of balances: the savings without the PRIMARY positions (pillar 3a and the like). */
    private static BigDecimal wealthOf(Map<String, BigDecimal> balance, List<TargetRow> targets) {
        return balance.entrySet().stream()
                .filter(e -> targets.stream().noneMatch(t -> t.name().equals(e.getKey()) && "PRIMARY".equals(t.kind())))
                .map(Map.Entry::getValue).reduce(BigDecimal.ZERO, BigDecimal::add).max(BigDecimal.ZERO);
    }

    /** The scenario's own tax table, else an earlier one of the same municipality and household as estimate. */
    private Tax taxOf(ScenarioRow s) {
        if (s.municipalityId() == null) {
            throw unprocessable("NO_MUNICIPALITY");
        }
        TaxProfile profile = taxProfiles.profile(s);
        List<TaxRowEntry> rows = people.taxRows(s.municipalityId(), s.year(), profile.hash());
        Integer estimatedFrom = null;
        if (rows.isEmpty()) {
            // not fetched yet: use the latest complete table of this municipality and household, marked as estimate
            var estimate = people.estimateTable(s.municipalityId(), profile.householdHash());
            if (estimate.isEmpty()) {
                throw unprocessable("NO_TAX_TABLE");
            }
            rows = people.taxRowsOf(estimate.get().id());
            estimatedFrom = estimate.get().year();
        }
        List<WealthRowEntry> wealthRows = people.wealthRows(s.municipalityId(), s.year(), profile.householdHash());
        WealthTaxTable wealthTable = wealthRows.isEmpty() ? null : new WealthTaxTable(wealthRows.stream()
                .map(r -> new WealthTaxTable.Row(r.wealth(), r.tax())).toList());
        return new Tax(new TaxTable(rows.stream().map(r -> new TaxRow(r.income(), r.tax())).toList()), estimatedFrom,
                wealthTable);
    }

    /**
     * Credits that count today become one extra group with one fixed monthly item per credit
     * (the payment is due on the last day of each month).
     */
    static List<Group> withCredits(List<Group> groups, List<BudgetCredit> credits,
                                   Predicate<BudgetCredit> counts) {
        List<Item> items = credits.stream()
                .filter(v -> counts.test(v) && v.summary().monthlyPayment().signum() > 0)
                .map(v -> new Item(v.credit().name(), v.summary().monthlyPayment(), Interval.MONTHLY,
                        AmountKind.FIXED, 1, true, v.credit().essential()))
                .toList();
        if (items.isEmpty()) {
            return groups;
        }
        String name = groups.stream().anyMatch(g -> g.name().equals(CREDIT_GROUP)) ? CREDIT_GROUP + " (automatisch)" : CREDIT_GROUP;
        List<Group> all = new ArrayList<>(groups);
        all.add(new Group(name, true, items));
        return all;
    }

    /**
     * Salary, deductions and monthly bonus of the scenario's employer on the reference day of the scenario year (see
     * {@link SalaryTimeline#referenceDay}): the start salary plus every raise or cut in effect.
     */
    private Salary salaryOf(ScenarioRow s) {
        EmployerRow employer = people.findEmployer(s.employerId())
                .orElseThrow(() -> unprocessable("NO_EMPLOYER"));
        LocalDate day = SalaryTimeline.referenceDay(s.year(), LocalDate.now(clock));
        BigDecimal gross = SalaryTimeline.grossOn(employer, salaryChanges.forEmployer(employer.id()), day);
        DeductionRow d = SalaryTimeline.deductionOn(people.deductions(employer.id()), day)
                .orElseThrow(() -> unprocessable("NO_SALARY_SETTINGS"));
        if (gross.signum() <= 0) {
            throw unprocessable("NO_SALARY_SETTINGS");
        }
        BigDecimal bonus = SalaryTimeline.bonusOn(employer, people.bonuses(employer.id()), day);
        return new Salary(gross, employer.hasThirteenthSalary(), d.ahvRate(), d.alvRate(), d.nbuRate(),
                d.pkMonthly(), bonus);
    }

    static Item toItem(ItemRow i) {
        return new Model.Item(i.name(), i.amount(), new Interval(i.timesPerYear()), AmountKind.valueOf(i.kind()),
                i.sharedBy(), i.active(), i.essential(),
                i.savingsSlot() == null ? null : Model.Slot.valueOf(i.savingsSlot()), i.free());
    }

    /** 422 with a machine-readable code that the frontend translates. */
    private static ResponseStatusException unprocessable(String code) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, code);
    }
}
