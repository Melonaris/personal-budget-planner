package ch.personalbudget.calc;

import ch.personalbudget.calc.Model.AmountKind;
import ch.personalbudget.calc.Model.Group;
import ch.personalbudget.calc.Model.Interval;
import ch.personalbudget.calc.Model.Item;
import ch.personalbudget.calc.Model.Rule;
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

    @Test
    void thirteenthSalaryRaisesYearlyGrossAndIsTaxedAsNormalIncome() {
        Salary s = new Salary(bd(5000), true, bd("0.053"), bd("0.011"), bd("0.002425"), bd(250));
        var r = BudgetCalculator.calculate(s, DemoData.taxTable(), List.of(), DemoData.params(), DemoData.plan("0"));
        assertThat(r.grossYearly()).isEqualByComparingTo("65000");
        assertThat(r.grossMonthly()).isEqualByComparingTo("5416.66"); // the 13th part is rounded down
        // the tax is looked up on the yearly NET income: 57681.80 -> first step above is 60000
        assertThat(r.taxYearly()).isEqualByComparingTo("6074");
    }

    // ---- monthly bonus ----

    private static BudgetCalculator.Result withBonus(boolean thirteenth, String bonus) {
        Salary s = new Salary(bd(6000), thirteenth, bd("0.053"), bd("0.011"), bd("0.002425"), bd(250), bd(bonus));
        return BudgetCalculator.calculate(s, DemoData.taxTable(), List.of(), DemoData.params(), DemoData.plan("0"));
    }

    @Test
    void theMonthlyBonusIsNotRaisedByTheThirteenthSalaryAndIsPartOfTheDeductionBase() {
        var r = withBonus(true, "80.60");
        assertThat(r.grossMonthly()).isEqualByComparingTo("6580.60");
        assertThat(r.ahv()).isEqualByComparingTo("348.75");
        assertThat(r.alv()).isEqualByComparingTo("72.40");
        assertThat(r.nbu()).isEqualByComparingTo("15.95");
        assertThat(r.net()).isEqualByComparingTo("5893.50");
        assertThat(r.grossYearly()).isEqualByComparingTo("78967.20");
    }

    @Test
    void theMonthlyBonusWithoutThirteenthSalary() {
        var r = withBonus(false, "80.60");
        assertThat(r.grossMonthly()).isEqualByComparingTo("6080.60");
        assertThat(r.ahv()).isEqualByComparingTo("322.25");
        assertThat(r.alv()).isEqualByComparingTo("66.90");
        assertThat(r.nbu()).isEqualByComparingTo("14.75");
        assertThat(r.net()).isEqualByComparingTo("5426.70");
        assertThat(r.grossYearly()).isEqualByComparingTo("72967.20");
    }

    // ---- tax lookup ----

    @Test
    void taxIsLookedUpOnTheYearlyNetNotOnTheGross() {
        // gross 72000 (a step of the demo table), but the net is 64217.40: the step above it (65000) counts
        var r = run("0");
        assertThat(r.grossYearly()).isEqualByComparingTo("72000");
        assertThat(r.taxYearly()).isEqualByComparingTo("7020");
    }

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
                .isEqualByComparingTo("16.67"); // rounded up to a whole Rappen
    }

    @Test
    void sharedPerWeekAndPerWorkdayKinds() {
        var p = DemoData.params(); // 2 homeoffice days, 5 holiday weeks
        Item shared = Item.fixed("Strom", "360", Interval.YEARLY, false).withKind(AmountKind.SHARED, 2);
        Item week = Item.fixed("Food", "85", Interval.MONTHLY, false).withKind(AmountKind.PER_WEEK, 1);
        Item day = Item.fixed("Dining", "20", Interval.MONTHLY, false).withKind(AmountKind.PER_WORKDAY, 1);
        assertThat(BudgetCalculator.monthlyAmount(shared, p)).isEqualByComparingTo("15");
        assertThat(BudgetCalculator.monthlyAmount(week, p)).isEqualByComparingTo("368.34");
        // 20 * (5 - 2) * ((52 - 5) / 12) = 235
        assertThat(BudgetCalculator.monthlyAmount(day, p)).isCloseTo(bd("235"), CENT);
    }

    // ---- budget ----

    @Test
    void budgetTotalsAndTaxAreCorrect() {
        var r = run("0");
        assertThat(r.taxYearly()).isEqualByComparingTo("7020");
        assertThat(r.taxMonthly()).isEqualByComparingTo("585");
        assertThat(r.disposable()).isCloseTo(bd("4766.45"), within(bd("0.0001")));
        assertThat(r.groupTotals().get("Fixkosten")).isCloseTo(bd("1855"), CENT);
        assertThat(r.groupTotals().get("Leben")).isCloseTo(bd("603.34"), within(bd("0.0001")));
        assertThat(r.groupTotals().get("Weiteres")).isCloseTo(bd("20"), CENT);
        assertThat(r.costsTotal()).isCloseTo(bd("2478.34"), within(bd("0.0001")));
        assertThat(r.surplus()).isCloseTo(bd("2288.11"), within(bd("0.0001")));
        assertThat(r.surplusPercent()).isEqualByComparingTo("48");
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
    void theSavingsTargetChecksTheSurplusOnDisposableIncomeAsTheOldThresholdDid() {
        List<Group> groups = List.of(new Group("Teuer", true,
                List.of(Item.fixed("Miete", "3500", Interval.MONTHLY, true))));
        var r = BudgetCalculator.calculate(DemoData.salary(), DemoData.taxTable(), groups,
                DemoData.params(), DemoData.plan("0"));
        // disposable 4766.45, surplus 1266.45 = 26.6 %  -> met at 20 %
        assertThat(savingsCheck(r).status()).isEqualTo(ShareTarget.Status.MET);
        assertThat(savingsCheck(r).percent()).isEqualTo(26);
        List<Group> tooExpensive = List.of(new Group("Teuer", true,
                List.of(Item.fixed("Miete", "3900", Interval.MONTHLY, true))));
        var r2 = BudgetCalculator.calculate(DemoData.salary(), DemoData.taxTable(), tooExpensive,
                DemoData.params(), DemoData.plan("0"));
        // surplus 866.45 = 18.2 % -> missed
        assertThat(savingsCheck(r2).status()).isEqualTo(ShareTarget.Status.MISSED);
        // shown rounded down: 18.2 % reads 18, never 19 or 20 while the target is missed
        assertThat(savingsCheck(r2).percent()).isEqualTo(18);
        assertThat(r2.surplusPercent()).isEqualByComparingTo("18");
    }

    /** The default savings target, as the service checks it: at least 20 % of net after taxes, on the surplus. */
    private static ShareTarget.Check savingsCheck(BudgetCalculator.Result r) {
        return ShareTarget.check(r.surplus(), r.disposable(), 20, ShareTarget.Base.NET_AFTER_TAX,
                ShareTarget.Mode.AT_LEAST);
    }

    // ---- savings split ----

    @Test
    void savingsSplitAfterPillar3a() {
        var r = run("5000");
        assertThat(r.pillar3aMonthly()).isEqualByComparingTo("105");
        assertThat(r.remainingToSplit()).isEqualByComparingTo("2183.11");
        assertThat(r.allocations().get("Notfallkonto")).isEqualByComparingTo("1091.55");
        // the first position without a limit takes the rounding rest
        assertThat(r.allocations().get("Anlage Fonds")).isEqualByComparingTo("545.79");
        assertThat(r.allocations().get("Sparkonto")).isEqualByComparingTo("545.77");
        assertThat(r.unallocated()).isEqualByComparingTo("0");
    }

    @Test
    void emergencyTargetIsSixMonthsOfEssentialsPlusPillar3a() {
        var r = run("5000");
        // essentials: Miete 1400 + Krankenkasse 400 + Lebensmittel 368.34 + Strom 15 = 2183.34; + 3a 105
        assertThat(r.essentialMonthly()).isCloseTo(bd("2183.34"), within(bd("0.0001")));
        assertThat(r.emergencyTarget()).isCloseTo(bd("13730.04"), CENT);
        assertThat(r.emergencyReached()).isFalse();
        assertThat(r.monthsToEmergencyTarget()).isCloseTo(bd("7.9977"), within(bd("0.001")));
    }

    @Test
    void whenEmergencyFundIsFullItsShareGoesToTheOthersInProportion() {
        var r = run("13730.04");
        assertThat(r.emergencyReached()).isTrue();
        assertThat(r.allocations().get("Notfallkonto")).isEqualByComparingTo("0");
        assertThat(r.allocations().get("Anlage Fonds")).isEqualByComparingTo("1091.56");
        assertThat(r.allocations().get("Sparkonto")).isEqualByComparingTo("1091.55");
        assertThat(r.monthsToEmergencyTarget()).isEqualByComparingTo("0");
    }

    @Test
    void withdrawalMakesTheFundFillAgain() {
        assertThat(run("13730.04").emergencyReached()).isTrue();
        assertThat(run("13000").emergencyReached()).isFalse();
        assertThat(run("13000").allocations().get("Notfallkonto")).isGreaterThan(BigDecimal.ZERO);
    }

    @Test
    void shortfallClampsTheSplitToZeroAndIsFlagged() {
        List<Group> groups = List.of(new Group("Alles", true,
                List.of(Item.fixed("Teuer", "4700", Interval.MONTHLY, true))));
        var r = BudgetCalculator.calculate(DemoData.salary(), DemoData.taxTable(), groups,
                DemoData.params(), DemoData.plan("0"));
        assertThat(r.surplus()).isLessThan(bd(105)); // 66.45: less than the monthly 3a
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

    private BudgetCalculator.Result withTargets(SavingsTarget... targets) {
        return BudgetCalculator.calculate(DemoData.salary(), DemoData.taxTable(), DemoData.groups(), DemoData.params(),
                new SavingsPlan(bd(1260), 6, bd(0), List.of(targets)));
    }

    @Test
    void aFixedEntryIsServedFirstAndThePercentEntriesShareTheRest() {
        var r = withTargets(
                new SavingsTarget("Reise", bd(0), false, Rule.FIXED, bd("300"), null, null, bd(0)),
                new SavingsTarget("A", bd("0.5"), false), new SavingsTarget("B", bd("0.5"), false));
        assertThat(r.allocations().get("Reise")).isEqualByComparingTo("300");
        assertThat(r.allocations().get("A").add(r.allocations().get("B")))
                .isEqualByComparingTo(r.remainingToSplit().subtract(bd(300)));
        assertThat(r.allocations().get("A").subtract(r.allocations().get("B")).abs()).isLessThanOrEqualTo(bd("0.01"));
        assertThat(r.unallocated()).isEqualByComparingTo("0");
    }

    @Test
    void anEntryAtItsAmountLimitGetsNothingAndTheOthersTakeOver() {
        var full = new SavingsTarget("A", bd("0.5"), false, Rule.PERCENT, bd(0), bd("1000"), null, bd("1000"));
        var open = new SavingsTarget("A", bd("0.5"), false, Rule.PERCENT, bd(0), bd("1000"), null, bd("999.99"));
        var other = new SavingsTarget("B", bd("0.5"), false);
        assertThat(withTargets(full, other).allocations().get("A")).isEqualByComparingTo("0");
        assertThat(withTargets(full, other).allocations().get("B")).isCloseTo(withTargets(full, other).remainingToSplit(), within(bd("0.000001")));
        // one cent below the limit: still gets its share (it may pass the limit in this month)
        assertThat(withTargets(open, other).allocations().get("A")).isGreaterThan(bd(0));
    }

    @Test
    void aFixbetragCountsTowardsMonthLimitsAndTheEmergencyTargetOnlyIfNotwendig() {
        var primary = new SavingsTarget("Saeule", bd(0), false, Rule.PRIMARY, bd("300"), null, null, bd(0));
        var limited = new SavingsTarget("A", bd("0.5"), false, Rule.PERCENT, bd(0), null, 2, bd("4577"));
        var other = new SavingsTarget("B", bd("0.5"), false);
        var plain = withTargets(primary, limited, other);
        var essential = withTargets(primary.withEssential(true), limited, other);
        assertThat(essential.emergencyTarget().subtract(plain.emergencyTarget())).isEqualByComparingTo("1800");
        // 4577 is above 2 months (2 x 2288.33) without the 300, and below it with it
        assertThat(plain.allocations().get("A")).isEqualByComparingTo("0");
        assertThat(essential.allocations().get("A")).isGreaterThan(bd(0));
    }

    @Test
    void aLimitInMonthsOfEssentialCostsIsMeasuredWithPillar3aIncluded() {
        // essential 2183.33 + 3a 105 = 2288.33 per month; 2 months = 4576.67
        var below = new SavingsTarget("A", bd("0.5"), false, Rule.PERCENT, bd(0), null, 2, bd("4576"));
        var reached = new SavingsTarget("A", bd("0.5"), false, Rule.PERCENT, bd(0), null, 2, bd("4577"));
        var other = new SavingsTarget("B", bd("0.5"), false);
        assertThat(withTargets(below, other).allocations().get("A")).isGreaterThan(bd(0));
        assertThat(withTargets(reached, other).allocations().get("A")).isEqualByComparingTo("0");
    }

    @Test
    void aFullFixedEntryFreesItsMoneyForThePercentEntriesOnly() {
        var fixedFull = new SavingsTarget("F", bd(0), false, Rule.FIXED, bd("300"), bd("500"), null, bd("500"));
        var a = new SavingsTarget("A", bd("1"), false);
        var r = withTargets(fixedFull, a);
        assertThat(r.allocations().get("F")).isEqualByComparingTo("0");
        assertThat(r.allocations().get("A")).isCloseTo(r.remainingToSplit(), within(bd("0.000001")));
    }

    @Test
    void sharesOfFixedEntriesDoNotCountForThe100Percent() {
        var fixed = new SavingsTarget("F", bd(0), false, Rule.FIXED, bd("100"), null, null, bd(0));
        var a = new SavingsTarget("A", bd("1"), false);
        assertThat(withTargets(fixed, a).allocations()).containsKeys("F", "A");
    }

    private BudgetCalculator.Result withoutLegacy3a(SavingsTarget... targets) {
        return BudgetCalculator.calculate(DemoData.salary(), DemoData.taxTable(), DemoData.groups(), DemoData.params(),
                new SavingsPlan(bd(0), 6, bd(0), List.of(targets)));
    }

    @Test
    void primaryPositionsAreTakenFirstAndReduceWhatIsLeftToSplit() {
        var pillar = new SavingsTarget("Säule 3a", bd(0), false, Rule.PRIMARY, bd("105"), null, null, bd(0));
        var buffer = new SavingsTarget("Puffer", bd(0), false, Rule.PRIMARY, bd("50"), null, null, bd(0));
        var a = new SavingsTarget("A", bd("1"), false);
        var r = withoutLegacy3a(pillar, buffer, a);
        assertThat(r.primaryAmounts().get("Säule 3a")).isEqualByComparingTo("105");
        assertThat(r.primaryAmounts().get("Puffer")).isEqualByComparingTo("50");
        assertThat(r.pillar3aMonthly()).isEqualByComparingTo("155");
        assertThat(r.remainingToSplit()).isEqualByComparingTo(Money.floorTo(r.surplus().subtract(bd(155)), Money.RAPPEN));
    }

    @Test
    void aPrimaryPositionAtItsLimitIsSkipped() {
        var pillar = new SavingsTarget("Säule 3a", bd(0), false, Rule.PRIMARY, bd("105"), bd("7000"), null, bd("7000"));
        var r = withoutLegacy3a(pillar, new SavingsTarget("A", bd("1"), false));
        assertThat(r.primaryAmounts().get("Säule 3a")).isEqualByComparingTo("0");
        assertThat(r.remainingToSplit()).isEqualByComparingTo(Money.floorTo(r.surplus(), Money.RAPPEN));
    }

    @Test
    void primaryPositionsAreMatchedEvenIfTheIncomeDoesNotCoverThem() {
        var big = new SavingsTarget("Muss", bd(0), false, Rule.PRIMARY, bd("99999"), null, null, bd(0));
        var r = withoutLegacy3a(big, new SavingsTarget("A", bd("1"), false));
        assertThat(r.primaryAmounts().get("Muss")).isEqualByComparingTo("99999");
        assertThat(r.shortfall()).isTrue();
        assertThat(r.allocations().get("A")).isEqualByComparingTo("0");
    }

    @Test
    void aYearlyFixbetragIsSpreadOverTwelveMonths() {
        var yearly = new SavingsTarget("Säule 3a", bd(0), false, Rule.PRIMARY, bd("1250"), 1, null, null, bd(0));
        var r = withoutLegacy3a(yearly, new SavingsTarget("A", bd("1"), false));
        assertThat(r.primaryAmounts().get("Säule 3a")).isEqualByComparingTo("104.17"); // rounded up
        assertThat(r.pillar3aMonthly()).isEqualByComparingTo("104.17");
    }

    @Test
    void aQuarterlyBetragszielAimsForAQuarterOfTheAmountPerMonthTimesFour() {
        var quarterly = new SavingsTarget("Steuern", bd(0), false, Rule.FIXED, bd("600"), 4, null, null, bd(0));
        var r = withoutLegacy3a(quarterly, new SavingsTarget("A", bd("1"), false));
        assertThat(r.allocations().get("Steuern")).isEqualByComparingTo("200");
    }
}
