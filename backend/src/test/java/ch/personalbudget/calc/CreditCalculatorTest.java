package ch.personalbudget.calc;

import ch.personalbudget.calc.CreditCalculator.Credit;
import ch.personalbudget.calc.CreditCalculator.Draw;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static ch.personalbudget.calc.Money.bd;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class CreditCalculatorTest {

    private static Credit demo() {
        return new Credit(bd("0.007"), LocalDate.of(2031, 1, 1), 120, List.of(
                new Draw(LocalDate.of(2026, 1, 1), bd(10000)),
                new Draw(LocalDate.of(2026, 7, 1), bd(5000))));
    }

    @Test
    void interestGrowsMonthlyBeforeRepaymentStarts() {
        var r = CreditCalculator.calculate(demo());
        assertThat(r.totalDrawn()).isEqualByComparingTo("15000");
        // expected values computed independently (Python): 10000*(1+i)^60 + 5000*(1+i)^54, i = 0.007/12
        assertThat(r.balanceAtStart()).isCloseTo(bd("15516.0509"), within(bd("0.0001")));
        assertThat(r.interestBeforeRepayment()).isCloseTo(bd("516.0509"), within(bd("0.0001")));
    }

    @Test
    void monthlyPaymentClearsTheBalanceWithinTheRuntime() {
        var r = CreditCalculator.calculate(demo());
        assertThat(r.monthlyPayment()).isEqualByComparingTo("133.92"); // rounded up to 0.01
        assertThat(r.months()).isEqualTo(120);
        assertThat(r.totalPaid()).isCloseTo(bd("16069.9559"), within(bd("0.001")));
        assertThat(r.totalInterest()).isCloseTo(bd("1069.9559"), within(bd("0.001")));
        var last = r.schedule().get(r.schedule().size() - 1);
        assertThat(last.balance().signum()).isZero();
        assertThat(last.payment()).isLessThanOrEqualTo(r.monthlyPayment());
    }

    @Test
    void zeroInterestIsBalanceDividedByMonths() {
        var credit = new Credit(bd(0), LocalDate.of(2031, 1, 1), 12,
                List.of(new Draw(LocalDate.of(2026, 1, 1), bd(12000))));
        var r = CreditCalculator.calculate(credit);
        assertThat(r.monthlyPayment()).isEqualByComparingTo("1000.00");
        assertThat(r.totalInterest()).isEqualByComparingTo("0");
    }

    @Test
    void drawAfterRepaymentStartIsRejected() {
        var credit = new Credit(bd("0.007"), LocalDate.of(2031, 1, 1), 12,
                List.of(new Draw(LocalDate.of(2032, 1, 1), bd(1000))));
        assertThatThrownBy(() -> CreditCalculator.calculate(credit)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void noDrawsMeansNoPayment() {
        var credit = new Credit(bd("0.007"), LocalDate.of(2031, 1, 1), 12, List.of());
        assertThat(CreditCalculator.calculate(credit).monthlyPayment()).isEqualByComparingTo("0");
    }
}
