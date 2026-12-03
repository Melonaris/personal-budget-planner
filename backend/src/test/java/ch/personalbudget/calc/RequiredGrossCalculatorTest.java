package ch.personalbudget.calc;

import org.junit.jupiter.api.Test;

import static ch.personalbudget.calc.Money.bd;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class RequiredGrossCalculatorTest {

    @Test
    void solvesGrossForTargetWithTenRoundsAndSafetyMargin() {
        // target 4000 after deductions and tax, PK 250, AHV+ALV+NBU 6.6425 %, margin 3 %
        var r = RequiredGrossCalculator.solve(bd(4000), bd(250), bd("0.066425"), bd("0.03"), DemoData.taxTable());
        // expected values computed independently (Python); the tax is looked up on the yearly net
        assertThat(r.grossMonthly()).isCloseTo(bd("5023.7715"), within(bd("0.0001")));
        assertThat(r.grossYearly()).isCloseTo(bd("60285.2583"), within(bd("0.001")));
        assertThat(r.taxYearly()).isCloseTo(bd("5280.81"), within(bd("0.005")));
        assertThat(r.settled()).isTrue();
    }

    @Test
    void resultReallyLeavesTheTarget() {
        var r = RequiredGrossCalculator.solve(bd(4000), bd(250), bd("0.066425"), bd("0.03"), DemoData.taxTable());
        var left = r.grossMonthly().multiply(bd("1").subtract(bd("0.066425")))
                .subtract(bd(250)).subtract(r.taxYearly().divide(bd(12), Money.MC));
        // net after deductions, PK and (margin-inflated) tax must be the wanted 4000
        assertThat(left).isCloseTo(bd(4000), within(bd("0.01")));
    }

    @Test
    void targetFromCostsMakesCostsEightyPercent() {
        assertThat(RequiredGrossCalculator.targetFromCosts(bd(2400))).isEqualByComparingTo("3000");
    }
}
