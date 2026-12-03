package ch.personalbudget.calc;

import ch.personalbudget.calc.Model.AmountKind;
import ch.personalbudget.calc.Model.Group;
import ch.personalbudget.calc.Model.Interval;
import ch.personalbudget.calc.Model.Item;
import ch.personalbudget.calc.Model.Salary;
import ch.personalbudget.calc.Model.SavingsPlan;
import ch.personalbudget.calc.Model.SavingsTarget;
import ch.personalbudget.calc.Model.TaxLookup;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static ch.personalbudget.calc.Money.bd;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class BudgetCalculatorTest {

    private static final org.assertj.core.data.Offset<BigDecimal> CENT = within(bd("0.005"));

    private static BudgetCalculator.Result run(String emergencyBalance) {
        return BudgetCalculator.calculate(DemoData.salary(), DemoData.taxTable(), DemoData.groups(),
                DemoData.params(), DemoData.plan(emergencyBalance));
    }

    // ---- rounding ----

    @Test
    void mroundRoundsToNearestFiveRappenAndHalfGoesUp() {
        assertThat(Money.mround(bd("1234.567"), bd("0.05"))).isEqualByComparingTo("1234.55");
        assertThat(Money.mround(bd("0.025"), bd("0.05"))).isEqualByComparingTo("0.05");
        assertThat(Money.mround(bd("0.024"), bd("0.05"))).isEqualByComparingTo("0");
    }

    // ---- gross to net ----

    @Test
    void deductionsAndNet() {
        var r = run("0");
        assertThat(r.grossMonthly()).isEqualByComparingTo("6000");
        assertThat(r.ahv()).isEqualByComparingTo("318.00");
        assertThat(r.alv()).isEqualByComparingTo("66.00");
        assertThat(r.nbu()).isEqualByComparingTo("14.55");
        assertThat(r.net()).isEqualByComparingTo("5351.45");
    }

    // ---- several jobs at once ----

    @Test
    void twoJobsAreDeductedSeparatelyAndTaxedOnTheCombinedGross() {
        Salary second = new Salary(bd(1000), false, bd("0.053"), bd("0.011"), bd("0.002425"), bd(40));
        var both = BudgetCalculator.calculate(List.of(DemoData.salary(), second), DemoData.taxTable(),
                DemoData.groups(), DemoData.params(), DemoData.plan("0"));
        var first = run("0");
        assertThat(both.grossYearly()).isEqualByComparingTo("84000");
        assertThat(both.grossMonthly()).isEqualByComparingTo("7000");
        // each job is rounded on its own: 318.00 + 53.00, 66.00 + 11.00, 14.55 + 2.45 (2.425 rounds to 2.45)
        assertThat(both.ahv()).isEqualByComparingTo("371.00");
        assertThat(both.alv()).isEqualByComparingTo("77.00");
        assertThat(both.nbu()).isEqualByComparingTo(first.nbu().add(bd("2.45")));
        assertThat(both.pk()).isEqualByComparingTo(first.pk().add(bd(40)));
        assertThat(both.net()).isEqualByComparingTo(
                bd(7000).subtract(both.ahv()).subtract(both.alv()).subtract(both.nbu()).subtract(both.pk()));
        // one tax lookup on 84000, not one per job
        assertThat(both.taxYearly()).isEqualByComparingTo(DemoData.taxTable().lookup(bd(84000)).tax());
        assertThat(both.taxYearly()).isGreaterThan(first.taxYearly());
    }

    @Test
    void aListWithOneJobGivesTheSameResultAsTheSingleJobCall() {
        var one = BudgetCalculator.calculate(List.of(DemoData.salary()), DemoData.taxTable(), DemoData.groups(),
                DemoData.params(), DemoData.plan("0"));
        assertThat(one).isEqualTo(run("0"));
    }

    @Test
    void noJobAtAllIsRejected() {
        assertThatThrownBy(() -> BudgetCalculator.calculate(List.<Salary>of(), DemoData.taxTable(),
                DemoData.groups(), DemoData.params(), DemoData.plan("0")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void thirteenthSalaryRaisesYearlyGrossAndIsTaxedAsNormalIncome() {
        Salary s = new Salary(bd(5000), true, bd("0.053"), bd("0.011"), bd("0.002425"), bd(250));
        var r = BudgetCalculator.calculate(s, DemoData.taxTable(), List.of(), DemoData.params(), DemoData.plan("0"));
        assertThat(r.grossYearly()).isEqualByComparingTo("65000");
        assertThat(r.grossMonthly()).isCloseTo(bd("5416.6667"), within(bd("0.0001")));
        // 65000 is exactly a step: that step's tax is used
        assertThat(r.taxYearly()).isEqualByComparingTo("7020");
    }

    // ---- tax lookup ----

    @Test
    void taxUsesFirstStepStrictlyAboveIncome() {
        TaxLookup l = DemoData.taxTable().lookup(bd(72000));
        assertThat(l.stepIncome()).isEqualByComparingTo("72500");
        assertThat(l.tax()).isEqualByComparingTo("8444");
        assertThat(l.aboveTable()).isFalse();
    }

    @Test
    void taxOnExactStepUsesThatStep() {
        assertThat(DemoData.taxTable().lookup(bd(72500)).stepIncome()).isEqualByComparingTo("72500");
        assertThat(DemoData.taxTable().lookup(bd(40000)).stepIncome()).isEqualByComparingTo("40000");
    }

    @Test
    void taxBelowFirstStepUsesFirstRow() {
        assertThat(DemoData.taxTable().lookup(bd(10000)).tax()).isEqualByComparingTo("2621");
    }

    @Test
    void taxAboveLastStepUsesLastRowAndWarns() {
        TaxLookup l = DemoData.taxTable().lookup(bd(200000));
        assertThat(l.tax()).isEqualByComparingTo("8993");
        assertThat(l.aboveTable()).isTrue();
        assertThat(DemoData.taxTable().lookup(bd(75000)).aboveTable()).isFalse();
    }

    // ---- item amounts ----

    @Test
    void monthlyAmountPerInterval() {
        var p = DemoData.params();
        assertThat(BudgetCalculator.monthlyAmount(Item.fixed("a", "100", Interval.MONTHLY, false), p)).isEqualByComparingTo("100");
        assertThat(BudgetCalculator.monthlyAmount(Item.fixed("a", "60", Interval.QUARTERLY, false), p)).isEqualByComparingTo("20");
        assertThat(BudgetCalculator.monthlyAmount(Item.fixed("a", "480", Interval.YEARLY, false), p)).isEqualByComparingTo("40");
        assertThat(BudgetCalculator.monthlyAmount(Item.fixed("a", "100", Interval.timesPerYear(2), false), p))
                .isCloseTo(bd("16.6667"), within(bd("0.0001")));
    }

    @Test
    void sharedPerWeekAndPerWorkdayKinds() {
        var p = DemoData.params(); // 2 homeoffice days, 5 holiday weeks
        Item shared = Item.fixed("Strom", "360", Interval.YEARLY, false).withKind(AmountKind.SHARED, 2);
        Item week = Item.fixed("Food", "85", Interval.MONTHLY, false).withKind(AmountKind.PER_WEEK, 1);
        Item day = Item.fixed("Dining", "20", Interval.MONTHLY, false).withKind(AmountKind.PER_WORKDAY, 1);
        assertThat(BudgetCalculator.monthlyAmount(shared, p)).isEqualByComparingTo("15");
        assertThat(BudgetCalculator.monthlyAmount(week, p)).isCloseTo(bd("368.3333"), within(bd("0.0001")));
        // 20 * (5 - 2) * ((52 - 5) / 12) = 235
        assertThat(BudgetCalculator.monthlyAmount(day, p)).isCloseTo(bd("235"), CENT);
    }

    // ---- budget ----

    @Test
    void budgetTotalsAndTaxAreCorrect() {
        var r = run("0");
        assertThat(r.taxYearly()).isEqualByComparingTo("8444");
        assertThat(r.taxMonthly()).isCloseTo(bd("703.6667"), within(bd("0.0001")));
        assertThat(r.disposable()).isCloseTo(bd("4647.7833"), within(bd("0.0001")));
        assertThat(r.groupTotals().get("Fixkosten")).isCloseTo(bd("1855"), CENT);
        assertThat(r.groupTotals().get("Leben")).isCloseTo(bd("603.3333"), within(bd("0.0001")));
        assertThat(r.groupTotals().get("Weiteres")).isCloseTo(bd("20"), CENT);
        assertThat(r.costsTotal()).isCloseTo(bd("2478.3333"), within(bd("0.0001")));
        assertThat(r.surplus()).isCloseTo(bd("2169.45"), CENT);
        assertThat(r.surplusPercent()).isEqualByComparingTo("47");
        assertThat(r.lowSavings()).isFalse();
    }

    @Test
    void inactiveItemsAndInactiveGroupsCountNothing() {
        List<Group> groups = List.of(
                new Group("An", true, List.of(Item.fixed("x", "100", Interval.MONTHLY, false),
                        Item.fixed("y", "50", Interval.MONTHLY, false).inactive())),
                new Group("Aus", false, List.of(Item.fixed("z", "1000", Interval.MONTHLY, true))));
        var r = BudgetCalculator.calculate(DemoData.salary(), DemoData.taxTable(), groups,
                DemoData.params(), DemoData.plan("0"));
        assertThat(r.costsTotal()).isEqualByComparingTo("100");
        assertThat(r.groupTotals().get("Aus")).isEqualByComparingTo("0");
        assertThat(r.essentialMonthly()).isEqualByComparingTo("0");
    }

    @Test
    void lowSavingsFlagWhenSurplusBelowThreshold() {
        List<Group> groups = List.of(new Group("Teuer", true,
                List.of(Item.fixed("Miete", "3500", Interval.MONTHLY, true))));
        var r = BudgetCalculator.calculate(DemoData.salary(), DemoData.taxTable(), groups,
                DemoData.params(), DemoData.plan("0"));
        // disposable 4647.78, surplus 1147.78 = 24.7 %  -> not low at 20 %
        assertThat(r.lowSavings()).isFalse();
        List<Group> tooExpensive = List.of(new Group("Teuer", true,
                List.of(Item.fixed("Miete", "3900", Interval.MONTHLY, true))));
        var r2 = BudgetCalculator.calculate(DemoData.salary(), DemoData.taxTable(), tooExpensive,
                DemoData.params(), DemoData.plan("0"));
        // surplus 747.78 = 16 % -> low
        assertThat(r2.lowSavings()).isTrue();
    }

    // ---- savings split ----

    @Test
    void savingsSplitAfterPillar3a() {
        var r = run("5000");
        assertThat(r.pillar3aMonthly()).isEqualByComparingTo("105");
        assertThat(r.remainingToSplit()).isCloseTo(bd("2064.45"), CENT);
        assertThat(r.allocations().get("Notfallkonto")).isCloseTo(bd("1032.225"), CENT);
        assertThat(r.allocations().get("Anlage Fonds")).isCloseTo(bd("516.1125"), CENT);
        assertThat(r.allocations().get("Sparkonto")).isCloseTo(bd("516.1125"), CENT);
        assertThat(r.unallocated()).isEqualByComparingTo("0");
    }

    @Test
    void emergencyTargetIsSixMonthsOfEssentialsPlusPillar3a() {
        var r = run("5000");
        // essentials: Miete 1400 + Krankenkasse 400 + Lebensmittel 368.33 + Strom 15 = 2183.33; + 3a 105
        assertThat(r.essentialMonthly()).isCloseTo(bd("2183.3333"), within(bd("0.0001")));
        assertThat(r.emergencyTarget()).isCloseTo(bd("13730"), CENT);
        assertThat(r.emergencyReached()).isFalse();
        assertThat(r.monthsToEmergencyTarget()).isCloseTo(bd("8.4575"), within(bd("0.001")));
    }

    @Test
    void whenEmergencyFundIsFullItsShareGoesToTheOthersInProportion() {
        var r = run("13730");
        assertThat(r.emergencyReached()).isTrue();
        assertThat(r.allocations().get("Notfallkonto")).isEqualByComparingTo("0");
        assertThat(r.allocations().get("Anlage Fonds")).isCloseTo(bd("1032.225"), CENT);
        assertThat(r.allocations().get("Sparkonto")).isCloseTo(bd("1032.225"), CENT);
        assertThat(r.monthsToEmergencyTarget()).isEqualByComparingTo("0");
    }

    @Test
    void withdrawalMakesTheFundFillAgain() {
        assertThat(run("13730").emergencyReached()).isTrue();
        assertThat(run("13000").emergencyReached()).isFalse();
        assertThat(run("13000").allocations().get("Notfallkonto")).isGreaterThan(BigDecimal.ZERO);
    }

    @Test
    void shortfallClampsTheSplitToZeroAndIsFlagged() {
        List<Group> groups = List.of(new Group("Alles", true,
                List.of(Item.fixed("Teuer", "4600", Interval.MONTHLY, true))));
        var r = BudgetCalculator.calculate(DemoData.salary(), DemoData.taxTable(), groups,
                DemoData.params(), DemoData.plan("0"));
        assertThat(r.surplus()).isLessThan(bd(105)); // less than the monthly 3a
        assertThat(r.shortfall()).isTrue();
        assertThat(r.remainingToSplit()).isEqualByComparingTo("0");
        assertThat(r.allocations().values()).allMatch(v -> v.signum() == 0);
    }

    @Test
    void sharesMustAddUpToOneHundredPercent() {
        SavingsPlan bad = new SavingsPlan(bd(0), 6, bd(0), List.of(
                new SavingsTarget("A", bd("0.6"), false), new SavingsTarget("B", bd("0.5"), false)));
        assertThatThrownBy(() -> BudgetCalculator.calculate(DemoData.salary(), DemoData.taxTable(),
                List.of(), DemoData.params(), bad))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("100 %");
    }
}
