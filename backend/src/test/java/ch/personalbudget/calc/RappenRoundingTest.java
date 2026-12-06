package ch.personalbudget.calc;

import ch.personalbudget.calc.Model.Group;
import ch.personalbudget.calc.Model.Interval;
import ch.personalbudget.calc.Model.Item;
import ch.personalbudget.calc.Model.Rule;
import ch.personalbudget.calc.Model.Salary;
import ch.personalbudget.calc.Model.SavingsPlan;
import ch.personalbudget.calc.Model.SavingsTarget;
import ch.personalbudget.calc.Model.TaxRow;
import ch.personalbudget.calc.Model.TaxTable;
import ch.personalbudget.calc.SavingsAllocator.Entry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

import static ch.personalbudget.calc.Money.bd;
import static org.assertj.core.api.Assertions.assertThat;

/** Salary, tax and savings split in whole Rappen; the rounding sink takes the rest of the split. */
class RappenRoundingTest {

    private static void is(BigDecimal actual, String expected) {
        assertThat(actual).isEqualByComparingTo(expected);
    }

    private static boolean multipleOf(BigDecimal value, String step) {
        return value.remainder(bd(step)).signum() == 0;
    }

    private static BigDecimal sum(Map<String, BigDecimal> amounts) {
        return amounts.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    // ---- gross, deductions, tax ----

    private static BudgetCalculator.Result salary(String base, boolean thirteenth, String pk, String taxYearly) {
        return BudgetCalculator.calculate(
                new Salary(bd(base), thirteenth, bd("0.053"), bd("0.011"), bd("0.002425"), bd(pk)),
                new TaxTable(List.of(new TaxRow(BigDecimal.ZERO, bd(taxYearly)))), List.of(), DemoData.params(),
                new SavingsPlan(BigDecimal.ZERO, 6, BigDecimal.ZERO, List.of()));
    }

    @Test
    void theAgreedExample() {
        var r = salary("7000", true, "276.30", "7000");
        is(r.grossMonthly(), "7583.33");
        is(r.ahv(), "401.90");
        is(r.alv(), "83.40");
        is(r.nbu(), "18.40");
        is(r.net(), "6803.33");
        is(r.taxMonthly(), "583.35");
        is(r.disposable(), "6219.98");
        is(r.grossYearly(), "91000"); // the yearly figure is not rounded
    }

    @Test
    void theThirteenthPartIsRoundedDownToARappen() {
        is(salary("5000", true, "0", "0").grossMonthly(), "5416.66");   // 416.666...
        is(salary("7000", true, "0", "0").grossMonthly(), "7583.33");   // 583.333...
        is(salary("6000", true, "0", "0").grossMonthly(), "6500");      // exact: nothing lost
        is(salary("5000.05", true, "0", "0").grossMonthly(), "5416.72"); // 416.6708...
        is(salary("7000", false, "0", "0").grossMonthly(), "7000");
    }

    @Test
    void taxIsRoundedUpToFiveRappenOnlyWhenNeeded() {
        is(salary("6000", false, "0", "7020").taxMonthly(), "585");      // already exact
        is(salary("6000", false, "0", "7000.20").taxMonthly(), "583.35"); // exactly on a step
        is(salary("6000", false, "0", "7000.21").taxMonthly(), "583.40"); // a hair above it
        is(salary("6000", false, "0", "1").taxMonthly(), "0.10");
        is(salary("6000", false, "0", "0").taxMonthly(), "0");
    }

    @Test
    void everyYearlyTaxGivesAMultipleOfFiveRappenThatIsNeverTooLow() {
        for (int francs = 0; francs <= 3000; francs++) {
            BigDecimal monthly = salary("6000", false, "0", String.valueOf(francs)).taxMonthly();
            BigDecimal exact = Money.div(bd(francs), Money.TWELVE);
            assertThat(multipleOf(monthly, "0.05")).as("tax %s", francs).isTrue();
            assertThat(monthly).as("tax %s", francs).isGreaterThanOrEqualTo(exact.setScale(9, RoundingMode.HALF_UP));
            assertThat(monthly.subtract(exact)).as("tax %s", francs).isLessThan(bd("0.05"));
        }
    }

    @Test
    void netAndNetAfterTaxAreAlwaysInWholeRappen() {
        for (int cents = 300_000; cents <= 1_500_000; cents += 1_237) {
            String base = BigDecimal.valueOf(cents, 2).toPlainString();
            for (boolean thirteenth : new boolean[]{false, true}) {
                var r = salary(base, thirteenth, "276.32", "7001");
                assertThat(multipleOf(r.grossMonthly(), "0.01")).as(base).isTrue();
                assertThat(multipleOf(r.ahv(), "0.05")).as(base).isTrue();
                assertThat(multipleOf(r.net(), "0.01")).as(base).isTrue();
                assertThat(multipleOf(r.disposable(), "0.01")).as(base).isTrue();
                is(r.disposable(), r.net().subtract(r.taxMonthly()).toPlainString());
            }
        }
    }

    // ---- the split: the allocator ----

    private static List<Entry> mix(int sink, String... percents) {
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < percents.length; i++) {
            Entry e = Entry.percent("P" + i, bd(percents[i]).movePointLeft(2), null);
            entries.add(i == sink ? e.asSink() : e);
        }
        return entries;
    }

    private static void split(String amount, List<Entry> entries, String... expected) {
        var r = SavingsAllocator.allocate(bd(amount), entries);
        List<BigDecimal> got = new ArrayList<>(r.amounts().values());
        for (int i = 0; i < expected.length; i++) {
            is(got.get(i), expected[i]);
        }
        is(sum(r.amounts()), amount);
        is(r.unallocated(), "0");
    }

    @Test
    void theExamplesFromTheDiscussion() {
        split("70", mix(0, "50", "25", "12.5", "12.5"), "35", "17.50", "8.75", "8.75");
        split("70.07", mix(0, "50", "25", "12.5", "12.5"), "35.06", "17.51", "8.75", "8.75");
        split("70", mix(0, "50", "6.25", "6.25", "12.5", "25"), "35.01", "4.37", "4.37", "8.75", "17.50");
        split("100.01", mix(2, "33.33", "33.33", "33.34"), "33.33", "33.33", "33.35");
        split("2183.11", mix(0, "50", "25", "25"), "1091.57", "545.77", "545.77");
    }

    @Test
    void edgeAmounts() {
        split("0", mix(0, "50", "50"), "0", "0");
        split("0.01", mix(1, "50", "50"), "0", "0.01");
        split("0.03", mix(3, "25", "25", "25", "25"), "0", "0", "0", "0.03");
        split("1234.57", mix(0, "100"), "1234.57");
        split("999999999.99", mix(1, "50", "50"), "499999999.99", "500000000.00");
    }

    @Test
    void withoutAFlagTheFirstEntryIsTheSink() {
        split("70.07", mix(-1, "50", "25", "12.5", "12.5"), "35.06", "17.51", "8.75", "8.75");
    }

    @Test
    void anEntryWithoutAShareNeverTakesTheRest() {
        split("0.03", mix(0, "0", "50", "50"), "0", "0.02", "0.01");
    }

    /** Every amount from 0.00 to 20.00 and some big ones, many mixes, every position as the sink. */
    @Test
    void everyMixAddsUpInWholeRappen() {
        List<String[]> mixes = new ArrayList<>(List.of(
                new String[]{"100"}, new String[]{"50", "50"}, new String[]{"50", "25", "25"},
                new String[]{"33.33", "33.33", "33.34"}, new String[]{"50", "25", "12.5", "12.5"},
                new String[]{"50", "6.25", "6.25", "12.5", "25"}, new String[]{"99.99", "0.01"},
                new String[]{"14.29", "14.29", "14.29", "14.29", "14.28", "14.28", "14.28"}));
        Random random = new Random(42);
        for (int m = 0; m < 20; m++) { // random mixes in hundredths of a percent that add up to 100
            int parts = 2 + random.nextInt(7);
            List<Integer> cuts = new ArrayList<>(List.of(0, 10_000));
            while (cuts.size() < parts + 1) {
                int cut = 1 + random.nextInt(9_999);
                if (!cuts.contains(cut)) {
                    cuts.add(cut);
                }
            }
            Collections.sort(cuts);
            String[] percents = new String[parts];
            for (int i = 0; i < parts; i++) {
                percents[i] = BigDecimal.valueOf(cuts.get(i + 1) - cuts.get(i), 2).toPlainString();
            }
            mixes.add(percents);
        }
        List<BigDecimal> amounts = new ArrayList<>();
        for (int cents = 0; cents <= 2000; cents++) {
            amounts.add(BigDecimal.valueOf(cents, 2));
        }
        for (int i = 0; i < 200; i++) {
            amounts.add(BigDecimal.valueOf(random.nextInt(10_000_000), 2));
        }
        for (String[] percents : mixes) {
            for (int sink = 0; sink < percents.length; sink++) {
                List<Entry> entries = mix(sink, percents);
                for (BigDecimal amount : amounts) {
                    var r = SavingsAllocator.allocate(amount, entries);
                    String what = amount + " " + Arrays.toString(percents) + " sink " + sink;
                    assertThat(sum(r.amounts())).as(what).isEqualByComparingTo(amount);
                    for (int i = 0; i < percents.length; i++) {
                        BigDecimal got = r.amounts().get("P" + i);
                        BigDecimal exact = amount.multiply(bd(percents[i])).movePointLeft(2);
                        assertThat(multipleOf(got, "0.01")).as(what).isTrue();
                        if (i == sink) { // never less than its share, at most n-1 Rappen more
                            assertThat(got).as(what).isGreaterThanOrEqualTo(exact);
                            assertThat(got.subtract(exact)).as(what)
                                    .isLessThanOrEqualTo(bd("0.01").multiply(bd(percents.length - 1)));
                        } else { // cut down, by less than a Rappen
                            assertThat(got).as(what).isLessThanOrEqualTo(exact);
                            assertThat(exact.subtract(got)).as(what).isLessThan(bd("0.01"));
                        }
                    }
                }
            }
        }
    }

    // ---- the split: through the budget ----

    /** No deductions and no tax: the surplus is the salary minus the costs. */
    private static BudgetCalculator.Result budget(String income, List<Item> costs, SavingsTarget... targets) {
        return BudgetCalculator.calculate(
                new Salary(bd(income), false, bd(0), bd(0), bd(0), bd(0)),
                new TaxTable(List.of(new TaxRow(BigDecimal.ZERO, BigDecimal.ZERO))),
                List.of(new Group("Kosten", true, costs)), DemoData.params(),
                new SavingsPlan(BigDecimal.ZERO, 6, BigDecimal.ZERO, List.of(targets)));
    }

    private static SavingsTarget percent(String name, String share) {
        return new SavingsTarget(name, bd(share), false);
    }

    /** Percentage position with a limit of 100: full if the balance is 100. */
    private static SavingsTarget limited(String name, String share, String balance) {
        return new SavingsTarget(name, bd(share), false, Rule.PERCENT, bd(0), bd(100), null, bd(balance));
    }

    private static String amounts(BudgetCalculator.Result r) {
        return r.allocations().entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue().setScale(2, RoundingMode.UNNECESSARY))
                .collect(Collectors.joining(" "));
    }

    @Test
    void theFlaggedPositionTakesTheRest() {
        var r = budget("100.01", List.of(), percent("A", "0.3333"), percent("B", "0.3333").withRoundingSink(),
                percent("C", "0.3334"));
        assertThat(amounts(r)).isEqualTo("A=33.33 B=33.34 C=33.34");
    }

    @Test
    void aPositionWithALimitIsNeverTheSinkEvenIfFlagged() {
        var r = budget("100.01", List.of(), limited("A", "0.3333", "0").withRoundingSink(), percent("B", "0.3333"),
                percent("C", "0.3334"));
        assertThat(amounts(r)).isEqualTo("A=33.33 B=33.34 C=33.34");
    }

    @Test
    void theEmergencyFundIsNeverTheSink() {
        var r = budget("0.03", List.of(), new SavingsTarget("Not", bd("0.5"), true).withRoundingSink(),
                percent("B", "0.5"));
        // the emergency target is 0 without essential costs, so it is full and B gets everything
        assertThat(amounts(r)).isEqualTo("Not=0.00 B=0.03");
        var filling = budget("1000.01", List.of(Item.fixed("Miete", "0.01", Interval.MONTHLY, true)),
                new SavingsTarget("Not", bd("0.5"), true).withRoundingSink(), percent("B", "0.25"), percent("C", "0.25"));
        assertThat(amounts(filling)).isEqualTo("Not=500.00 B=250.00 C=250.00");
    }

    @Test
    void whenAPositionIsFullTheSinkStillTakesTheRest() {
        var r = budget("100.01", List.of(), limited("A", "0.5", "100"), percent("B", "0.25"),
                percent("C", "0.25").withRoundingSink());
        assertThat(amounts(r)).isEqualTo("A=0.00 B=50.00 C=50.01");
    }

    @Test
    void ifEveryPositionHasALimitTheFirstOpenOneTakesTheRest() {
        var r = budget("100.01", List.of(), limited("A", "0.5", "100"), limited("B", "0.25", "0"),
                limited("C", "0.25", "0"));
        assertThat(amounts(r)).isEqualTo("A=0.00 B=50.01 C=50.00");
        is(r.unallocated(), "0");
    }

    @Test
    void ifEveryPositionIsFullTheMoneyStaysUnallocated() {
        var r = budget("100.01", List.of(), limited("A", "0.5", "100"), limited("B", "0.5", "100"));
        assertThat(amounts(r)).isEqualTo("A=0.00 B=0.00");
        is(r.unallocated(), "100.01");
    }

    @Test
    void ofTwoFlaggedPositionsTheFirstCounts() {
        var r = budget("0.01", List.of(), percent("A", "0.2"), percent("B", "0.4").withRoundingSink(),
                percent("C", "0.4").withRoundingSink());
        assertThat(amounts(r)).isEqualTo("A=0.00 B=0.01 C=0.00");
    }

    @Test
    void everyMonthlyCostIsRoundedUpToAWholeRappen() {
        // 100 / 12 = 8.333...
        var r = budget("1000", List.of(Item.fixed("x", "100", Interval.YEARLY, false)), percent("A", "0.5"),
                percent("B", "0.5"));
        is(r.costsTotal(), "8.34");
        is(r.surplus(), "991.66");
        is(r.remainingToSplit(), "991.66");
        assertThat(amounts(r)).isEqualTo("A=495.83 B=495.83");
    }

    @Test
    void totalsAreTheSumOfTheRoundedAmounts() {
        // shown as 8.34 each, so twelve of them are 100.08 and not 100
        List<Item> twelve = Collections.nCopies(12, Item.fixed("x", "100", Interval.YEARLY, false));
        var r = budget("1000", twelve, percent("A", "1"));
        is(r.costsTotal(), "100.08");
        is(r.remainingToSplit(), "899.92");
    }

    @Test
    void divisionDustDoesNotAddARappen() {
        // 20 * 3 days * (47 / 12) weeks is exactly 235, although 47 / 12 is not exact
        Item workday = Item.fixed("x", "20", Interval.MONTHLY, false).withKind(Model.AmountKind.PER_WORKDAY, 1);
        is(BudgetCalculator.monthlyAmount(workday, DemoData.params()), "235");
    }

    @Test
    void theSavingsCardAddsUpForAnyCosts() {
        Random random = new Random(7);
        var primary = new SavingsTarget("P", bd(0), false, Rule.PRIMARY, bd("1250"), 1, null, null, bd(0));
        for (int run = 0; run < 2000; run++) {
            List<Item> costs = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                Item item = Item.fixed("c" + i, BigDecimal.valueOf(random.nextInt(60_000), 2).toPlainString(),
                        Interval.timesPerYear(1 + random.nextInt(12)), i % 2 == 0);
                costs.add(item.withKind(Model.AmountKind.values()[random.nextInt(4)], 1 + random.nextInt(3)));
            }
            var r = budget("20000", costs, primary, percent("A", "0.5"), percent("B", "0.25"), percent("C", "0.25"));
            if (r.shortfall()) {
                continue;
            }
            BigDecimal shown = costs.stream().map(c -> BudgetCalculator.monthlyAmount(c, DemoData.params()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(r.costsTotal()).isEqualByComparingTo(shown);
            assertThat(multipleOf(r.surplus(), "0.01")).isTrue();
            assertThat(r.surplus()).isEqualByComparingTo(r.pillar3aMonthly().add(r.remainingToSplit()));
            assertThat(sum(r.allocations())).isEqualByComparingTo(r.remainingToSplit());
        }
    }

    @Test
    void fixedAmountsAreRoundedDownAndEverythingAddsUp() {
        var quarterly = new SavingsTarget("F", bd(0), false, Rule.FIXED, bd("100"), 4, null, null, bd(0));
        var r = budget("100", List.of(), quarterly, percent("A", "0.5"), percent("B", "0.5"));
        assertThat(amounts(r)).isEqualTo("F=33.33 A=33.34 B=33.33"); // F: 33.333... a month
        is(sum(r.allocations()), "100");
    }

    @Test
    void aFixedAmountLargerThanTheRestTakesOnlyTheRest() {
        var fixed = new SavingsTarget("F", bd(0), false, Rule.FIXED, bd("500"), null, null, bd(0));
        var r = budget("99.99", List.of(), fixed, percent("A", "1"));
        assertThat(amounts(r)).isEqualTo("F=99.99 A=0.00");
    }

    @Test
    void primaryAmountsAreRoundedUp() {
        var quarterly = new SavingsTarget("P", bd(0), false, Rule.PRIMARY, bd("100"), 4, null, null, bd(0));
        var r = budget("100", List.of(), quarterly, percent("A", "1"));
        is(r.primaryAmounts().get("P"), "33.34");
        is(r.remainingToSplit(), "66.66");
        assertThat(r.shortfall()).isFalse();
    }

    @Test
    void beingShortByARappenAfterRoundingIsAShortfall() {
        // 100 - 66.67 = 33.33 is left, the primary position takes 33.34
        var primary = new SavingsTarget("P", bd(0), false, Rule.PRIMARY, bd("100"), 4, null, null, bd(0));
        var r = budget("100", List.of(Item.fixed("x", "800", Interval.YEARLY, false)), primary, percent("A", "1"));
        assertThat(r.shortfall()).isTrue();
        is(r.remainingToSplit(), "0");
        is(r.allocations().get("A"), "0");
    }

    // ---- totals and positions, calculated here and not in the browser ----

    @Test
    void theSavingsTotalIsPrimaryPlusSplitPlusOwnPositions() {
        var primary = new SavingsTarget("P", bd(0), false, Rule.PRIMARY, bd("100"), 4, null, null, bd(0));
        var r = BudgetCalculator.calculate(
                new Salary(bd("1000"), false, bd(0), bd(0), bd(0), bd(0)),
                new TaxTable(List.of(new TaxRow(BigDecimal.ZERO, BigDecimal.ZERO))),
                List.of(new Group("Sparen", true, List.of(Item.fixed("x", "100", Interval.YEARLY, false)), true)),
                DemoData.params(), new SavingsPlan(BigDecimal.ZERO, 6, BigDecimal.ZERO,
                        List.of(primary, percent("A", "1"))));
        is(r.savingsTotal(), "1000"); // 33.34 + 958.32 + 8.34
        is(r.pillar3aMonthly().add(r.allocations().get("A")).add(r.groupTotals().get("Sparen")), "1000");
    }

    @Test
    void aPositionKnowsItsLimitProgressAndMonthsToGo() {
        var chf = new SavingsTarget("A", bd("1"), false, Rule.PERCENT, bd(0), bd("1000"), null, bd("250"));
        var p = budget("100", List.of(), chf).positions().get("A");
        is(p.balance(), "250");
        is(p.limit(), "1000");
        assertThat(p.percent()).isEqualTo(25);
        assertThat(p.reached()).isFalse();
        assertThat(p.months()).isEqualTo(8); // 750 at 100 a month: 7.5
    }

    @Test
    void monthsToGoAreExactWhereFloatingPointWouldAddOne() {
        // 0.30 to go at 0.10 a month is 3 months; in floating point (0.4 - 0.1) / 0.1 is a little over 3
        var chf = new SavingsTarget("A", bd("1"), false, Rule.PERCENT, bd(0), bd("0.40"), null, bd("0.10"));
        assertThat(budget("0.10", List.of(), chf).positions().get("A").months()).isEqualTo(3);
    }

    @Test
    void positionsWithoutALimitReachedOrNotSaving() {
        var full = new SavingsTarget("F", bd("0.5"), false, Rule.PERCENT, bd(0), bd("100"), null, bd("150"));
        var open = percent("O", "0.5");
        var r = budget("100", List.of(), full, open);
        assertThat(r.positions().get("F").reached()).isTrue();
        assertThat(r.positions().get("F").percent()).isEqualTo(100);
        assertThat(r.positions().get("F").months()).isZero();
        assertThat(r.positions().get("O").limit()).isNull();
        assertThat(r.positions().get("O").months()).isNull();
        var nothing = new SavingsTarget("N", bd("1"), false, Rule.PERCENT, bd(0), bd("100"), null, bd("0"));
        assertThat(budget("0", List.of(), nothing).positions().get("N").months()).isNull();
    }

    @Test
    void aLimitInMonthsCountsThePrimaryAmountInWholeRappen() {
        var primary = new SavingsTarget("P", bd(0), false, Rule.PRIMARY, bd("100"), 4, null, null, bd(0)).withEssential(true); // only a notwendig Fixbetrag counts
        var months = new SavingsTarget("A", bd("1"), false, Rule.PERCENT, bd(0), null, 3, bd(0));
        var r = budget("100", List.of(Item.fixed("Miete", "10", Interval.MONTHLY, true)), primary, months);
        is(r.positions().get("A").limit(), "130.02"); // 3 x (10 + 33.34)
    }

    @Test
    void aShortfallSplitsNothing() {
        var r = budget("100", List.of(Item.fixed("x", "200", Interval.MONTHLY, false)), percent("A", "1"));
        assertThat(r.shortfall()).isTrue();
        is(r.remainingToSplit(), "0");
        is(r.allocations().get("A"), "0");
    }
}
