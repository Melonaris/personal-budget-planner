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
        return new Credit(bd("0.007"), null, LocalDate.of(2031, 1, 1), 120, List.of(
                new Draw(LocalDate.of(2026, 1, 1), bd(10000)),
                new Draw(LocalDate.of(2026, 7, 1), bd(5000))));
    }

    // All expected values were computed independently in Python (simulating every month, payment found by trial).

    @Test
    void interestIsChargedAtEveryYearEndBeforeRepaymentStarts() {
        var r = CreditCalculator.calculate(demo());
        assertThat(r.totalDrawn()).isEqualByComparingTo("15000");
        // 15000 * 1.007^5: the draw of July 2026 gets the full yearly interest as well
        assertThat(r.balanceAtStart()).isCloseTo(bd("15532.4016"), within(bd("0.0001")));
        assertThat(r.interestBeforeRepayment()).isCloseTo(bd("532.4016"), within(bd("0.0001")));
    }

    @Test
    void noInterestBeforeItsFirstDate() {
        var credit = new Credit(bd("0.007"), LocalDate.of(2029, 1, 1), LocalDate.of(2031, 1, 1), 120, demo().draws());
        // only the year ends 2029 and 2030 count: 15000 * 1.007^2
        assertThat(CreditCalculator.calculate(credit).balanceAtStart()).isCloseTo(bd("15210.735"), within(bd("0.0001")));
    }

    @Test
    void monthlyPaymentClearsTheBalanceWithinTheRuntime() {
        var r = CreditCalculator.calculate(demo());
        assertThat(r.monthlyPayment()).isEqualByComparingTo("133.54"); // rounded up to 0.01
        assertThat(r.months()).isEqualTo(120);
        assertThat(r.totalPaid()).isCloseTo(bd("16024.4742"), within(bd("0.001")));
        assertThat(r.totalInterest()).isCloseTo(bd("1024.4742"), within(bd("0.001")));
        var last = r.schedule().getLast();
        assertThat(last.balance().signum()).isZero();
        assertThat(last.payment()).isLessThanOrEqualTo(r.monthlyPayment());
    }

    @Test
    void aStudentLoanWithoutInterestUntilTheRepayment() {
        LocalDate start = LocalDate.of(2029, 1, 1);
        var credit = new Credit(bd("0.02"), start, start, 60, List.of(new Draw(LocalDate.of(2024, 9, 1), bd(20000))));
        var r = CreditCalculator.calculate(credit);
        assertThat(r.balanceAtStart()).isEqualByComparingTo("20000");
        assertThat(r.monthlyPayment()).isEqualByComparingTo("346.67");
        assertThat(r.totalInterest()).isCloseTo(bd("799.828"), within(bd("0.001")));
    }

    @Test
    void theRepaymentMayStartAndEndWithinAYear() {
        LocalDate start = LocalDate.of(2027, 7, 1);
        var credit = new Credit(bd("0.05"), null, start, 18, List.of(new Draw(start, bd(12000))));
        var r = CreditCalculator.calculate(credit);
        assertThat(r.monthlyPayment()).isEqualByComparingTo("688.53");
        assertThat(r.months()).isEqualTo(18);
        assertThat(r.totalPaid()).isCloseTo(bd("12393.441"), within(bd("0.001")));
    }

    @Test
    void zeroInterestIsBalanceDividedByMonths() {
        var credit = new Credit(bd(0), null, LocalDate.of(2031, 1, 1), 12,
                List.of(new Draw(LocalDate.of(2026, 1, 1), bd(12000))));
        var r = CreditCalculator.calculate(credit);
        assertThat(r.monthlyPayment()).isEqualByComparingTo("1000.00");
        assertThat(r.totalInterest()).isEqualByComparingTo("0");
    }

    @Test
    void drawAfterRepaymentStartIsRejected() {
        var credit = new Credit(bd("0.007"), null, LocalDate.of(2031, 1, 1), 12,
                List.of(new Draw(LocalDate.of(2032, 1, 1), bd(1000))));
        assertThatThrownBy(() -> CreditCalculator.calculate(credit)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void noDrawsMeansNoPayment() {
        var credit = new Credit(bd("0.007"), null, LocalDate.of(2031, 1, 1), 12, List.of());
        assertThat(CreditCalculator.calculate(credit).monthlyPayment()).isEqualByComparingTo("0");
    }
}
