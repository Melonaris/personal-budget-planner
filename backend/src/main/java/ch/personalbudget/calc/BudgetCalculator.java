package ch.personalbudget.calc;

import ch.personalbudget.calc.Model.AmountKind;
import ch.personalbudget.calc.Model.Group;
import ch.personalbudget.calc.Model.Item;
import ch.personalbudget.calc.Model.Params;
import ch.personalbudget.calc.Model.Salary;
import ch.personalbudget.calc.Model.SavingsPlan;
import ch.personalbudget.calc.Model.Rule;
import ch.personalbudget.calc.Model.SavingsTarget;
import ch.personalbudget.calc.Model.TaxLookup;
import ch.personalbudget.calc.Model.TaxTable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static ch.personalbudget.calc.Money.HUNDRED;
import static ch.personalbudget.calc.Money.TWELVE;
import static ch.personalbudget.calc.Money.bd;
import static ch.personalbudget.calc.Money.div;

/**
 * Monthly budget: gross -> deductions -> net -> tax -> costs -> surplus -> savings split.
 * Every formula is documented in REQUIREMENTS.md section 5.
 */
public final class BudgetCalculator {

    private static final BigDecimal RAPPEN_STEP = bd("0.05");
    private static final BigDecimal WEEKS_PER_YEAR = bd(52);
    private static final BigDecimal WORKDAYS_PER_WEEK = bd(5);
    private static final BigDecimal TOLERANCE = bd("0.000000001");

    private BudgetCalculator() {
    }

    public record Result(
            BigDecimal grossYearly, BigDecimal grossMonthly,
            BigDecimal ahv, BigDecimal alv, BigDecimal nbu, BigDecimal pk,
            BigDecimal net,
            BigDecimal taxYearly, BigDecimal taxMonthly, boolean taxAboveTable,
            BigDecimal disposable,
            Map<String, BigDecimal> groupTotals, BigDecimal costsTotal,
            BigDecimal surplus, BigDecimal surplusPercent, boolean lowSavings,
            BigDecimal pillar3aMonthly, BigDecimal remainingToSplit, boolean shortfall,
            BigDecimal essentialMonthly, BigDecimal emergencyTarget, boolean emergencyReached,
            BigDecimal monthsToEmergencyTarget,
            Map<String, BigDecimal> allocations, BigDecimal unallocated, Map<String, BigDecimal> primaryAmounts) {

        /**
         * The result without everything that depends on the tax: it stays empty (null, no split), so it can be
         * shown while there is no tax table yet.
         */
        public Result withoutTax() {
            return new Result(grossYearly, grossMonthly, ahv, alv, nbu, pk, net, null, null, false, null,
                    groupTotals, costsTotal, null, null, false, pillar3aMonthly, null, false, essentialMonthly,
                    emergencyTarget, emergencyReached, null, Map.of(), null, primaryAmounts);
        }

        /** Same result with all amounts rounded to {@code scale} decimals, for display and for the API. */
        public Result rounded(int scale) {
            Map<String, BigDecimal> totals = new LinkedHashMap<>();
            groupTotals.forEach((k, v) -> totals.put(k, r(v, scale)));
            Map<String, BigDecimal> alloc = new LinkedHashMap<>();
            allocations.forEach((k, v) -> alloc.put(k, r(v, scale)));
            Map<String, BigDecimal> prim = new LinkedHashMap<>();
            primaryAmounts.forEach((k, v) -> prim.put(k, r(v, scale)));
            return new Result(r(grossYearly, scale), r(grossMonthly, scale), r(ahv, scale), r(alv, scale),
                    r(nbu, scale), r(pk, scale), r(net, scale), r(taxYearly, scale), r(taxMonthly, scale),
                    taxAboveTable, r(disposable, scale), totals, r(costsTotal, scale), r(surplus, scale),
                    surplusPercent, lowSavings, r(pillar3aMonthly, scale), r(remainingToSplit, scale), shortfall,
                    r(essentialMonthly, scale), r(emergencyTarget, scale), emergencyReached,
                    r(monthsToEmergencyTarget, scale), alloc, r(unallocated, scale), prim);
        }

        private static BigDecimal r(BigDecimal v, int scale) {
            return v == null ? null : Money.round(v, scale);
        }
    }

    /** Monthly amount of one item. Spreadsheet: IF(interval="jährlich", D/12, IF("quartal", D*4/12, D)). */
    public static BigDecimal monthlyAmount(Item item, Params params) {
        // sharedBy applies to every kind: only this person's part of the amount counts
        BigDecimal amount = item.sharedBy() == 1 ? item.amount() : div(item.amount(), bd(item.sharedBy()));
        return switch (item.kind()) {
            case FIXED, SHARED -> perMonth(amount, item);
            case PER_WEEK -> amount.multiply(WEEKS_PER_YEAR).divide(TWELVE, Money.MC);
            case PER_WORKDAY -> {
                BigDecimal days = WORKDAYS_PER_WEEK.subtract(params.homeofficeDaysPerWeek());
                BigDecimal weeks = div(WEEKS_PER_YEAR.subtract(params.holidayWeeks()), TWELVE);
                yield amount.multiply(days).multiply(weeks);
            }
        };
    }

    private static BigDecimal perMonth(BigDecimal amount, Item item) {
        return amount.multiply(bd(item.interval().timesPerYear())).divide(TWELVE, Money.MC);
    }

    /** One social deduction on the monthly gross, rounded to 5 Rappen. */
    private static BigDecimal deduction(BigDecimal grossMonthly, BigDecimal rate) {
        return Money.mround(grossMonthly.multiply(rate), RAPPEN_STEP);
    }

    /** The 13th salary is paid on the base only, the monthly bonus twelve times. */
    public static BigDecimal grossYearly(Salary salary) {
        return salary.baseGrossMonthly().multiply(bd(salary.hasThirteenthSalary() ? 13 : 12))
                .add(salary.monthlyBonus().multiply(TWELVE));
    }

    public static Result calculate(Salary salary, TaxTable taxTable, List<Group> groups,
                                   Params params, SavingsPlan plan) {
        validateShares(plan);

        // 1. gross -> net
        BigDecimal grossYearly = grossYearly(salary);
        BigDecimal gross = div(grossYearly, TWELVE);
        BigDecimal ahv = deduction(gross, salary.ahvRate());
        BigDecimal alv = deduction(gross, salary.alvRate());
        BigDecimal nbu = deduction(gross, salary.nbuRate());
        BigDecimal net = gross.subtract(ahv).subtract(alv).subtract(nbu).subtract(salary.pkMonthly());

        // 2. tax (looked up on the yearly NET income: the tax tables are keyed by net) and disposable income
        TaxLookup lookup = taxTable.lookup(net.multiply(TWELVE));
        BigDecimal taxMonthly = div(lookup.tax(), TWELVE);
        BigDecimal disposable = net.subtract(taxMonthly);

        // 3. costs: only active items in active groups
        Map<String, BigDecimal> groupTotals = new LinkedHashMap<>();
        BigDecimal costs = BigDecimal.ZERO;
        BigDecimal essential = BigDecimal.ZERO;
        for (Group group : groups) {
            BigDecimal total = BigDecimal.ZERO;
            if (group.active()) {
                for (Item item : group.items()) {
                    if (!item.active()) {
                        continue;
                    }
                    // Freiverfügbar savings are not a cost: they stay in the surplus
                    if (group.savings() && item.free()) {
                        continue;
                    }
                    BigDecimal monthly = monthlyAmount(item, params);
                    total = total.add(monthly);
                    if (item.essential()) {
                        essential = essential.add(monthly);
                    }
                }
            }
            groupTotals.put(group.name(), total);
            costs = costs.add(total);
        }

        // 4. surplus and the "is it at least 20 %?" check (on disposable income)
        BigDecimal surplus = disposable.subtract(costs);
        BigDecimal percent = disposable.signum() > 0
                ? Money.round(div(surplus, disposable).multiply(HUNDRED), 0) : null;
        boolean low = surplus.compareTo(params.savingsThreshold().multiply(disposable)) < 0;

        // 5. savings: pillar 3a first, then the user-defined split
        // primary positions (and the old single pillar 3a amount) are paid in full, whatever the income;
        // a primary position that has reached its limit is skipped. The planned total (also the full ones)
        // is what "months of costs" limits are measured with.
        BigDecimal pillar3aLegacy = div(plan.pillar3aYearly(), TWELVE);
        BigDecimal pillar3a = pillar3aLegacy;   // planned total
        BigDecimal primaryPaid = pillar3aLegacy;
        for (SavingsTarget t : plan.targets()) {
            if (t.rule() == Rule.PRIMARY) {
                pillar3a = pillar3a.add(t.monthly());
            }
        }
        Map<String, BigDecimal> primaryAmounts = new LinkedHashMap<>();
        for (SavingsTarget t : plan.targets()) {
            if (t.rule() == Rule.PRIMARY) {
                BigDecimal limit = limitOf(t, essential, pillar3a);
                boolean full = limit != null && t.balance().compareTo(limit) >= 0;
                BigDecimal paid = full ? BigDecimal.ZERO : t.monthly();
                primaryAmounts.put(t.name(), paid);
                primaryPaid = primaryPaid.add(paid);
            }
        }
        BigDecimal remainingRaw = surplus.subtract(primaryPaid);
        boolean shortfall = remainingRaw.signum() < 0;
        BigDecimal remaining = shortfall ? BigDecimal.ZERO : remainingRaw;

        BigDecimal emergencyTarget = bd(plan.emergencyMonths()).multiply(essential.add(pillar3a));
        boolean reached = plan.emergencyBalance().compareTo(emergencyTarget) >= 0;

        // the emergency fund is limited by its target: once the balance has reached it, it gets nothing and the
        // rest goes to the other entries (see SavingsAllocator)
        List<SavingsAllocator.Entry> entries = new ArrayList<>();
        for (SavingsTarget t : plan.targets()) {
            if (t.rule() == Rule.PRIMARY) {
                continue;
            }
            // the month it crosses the limit it may go past it; from the next month on it is full
            BigDecimal limit = limitOf(t, essential, pillar3a);
            boolean full = t.emergencyFund() ? reached : limit != null && t.balance().compareTo(limit) >= 0;
            BigDecimal room = full ? BigDecimal.ZERO : null;
            entries.add(t.rule() == Rule.FIXED ? SavingsAllocator.Entry.fixed(t.name(), t.monthly(), room)
                    : SavingsAllocator.Entry.percent(t.name(), t.share(), room));
        }
        SavingsAllocator.Allocation split = SavingsAllocator.allocate(remaining, entries);
        Map<String, BigDecimal> allocations = split.amounts();
        BigDecimal allocated = remaining.subtract(split.unallocated());
        BigDecimal emergencyContribution = BigDecimal.ZERO;
        for (SavingsTarget t : plan.targets()) {
            if (t.emergencyFund() && t.rule() != Rule.PRIMARY) {
                emergencyContribution = emergencyContribution.add(allocations.get(t.name()));
            }
        }

        BigDecimal months = null;
        if (reached) {
            months = BigDecimal.ZERO;
        } else if (emergencyContribution.signum() > 0) {
            months = div(emergencyTarget.subtract(plan.emergencyBalance()), emergencyContribution);
        }

        return new Result(grossYearly, gross, ahv, alv, nbu, salary.pkMonthly(), net,
                lookup.tax(), taxMonthly, lookup.aboveTable(), disposable,
                groupTotals, costs, surplus, percent, low,
                primaryPaid, remaining, shortfall,
                essential, emergencyTarget, reached, months,
                allocations, remaining.subtract(allocated), primaryAmounts);
    }

    /** Limit of a position in CHF: a fixed amount, or N months of (essential costs + primary savings); null = none. */
    private static BigDecimal limitOf(SavingsTarget t, BigDecimal essential, BigDecimal primaryPlanned) {
        if (t.limitAmount() != null) {
            return t.limitAmount();
        }
        return t.limitMonths() != null ? bd(t.limitMonths()).multiply(essential.add(primaryPlanned)) : null;
    }

    private static void validateShares(SavingsPlan plan) {
        if (plan.targets().isEmpty()) {
            return; // no savings targets defined yet: nothing to split
        }
        BigDecimal sum = BigDecimal.ZERO;
        boolean any = false;
        for (SavingsTarget t : plan.targets()) {
            if (t.rule() == Rule.PERCENT) {
                sum = sum.add(t.share());
                any = true;
            }
        }
        if (any && sum.subtract(BigDecimal.ONE).abs().compareTo(TOLERANCE) > 0) {
            throw new IllegalArgumentException("savings shares must add up to 100 %, got " + sum.multiply(HUNDRED) + " %");
        }
    }

    /** Kept for completeness: amount kinds that ignore the interval. */
    public static boolean ignoresInterval(AmountKind kind) {
        return kind == AmountKind.PER_WEEK || kind == AmountKind.PER_WORKDAY;
    }
}
