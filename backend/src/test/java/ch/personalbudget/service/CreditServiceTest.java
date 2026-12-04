package ch.personalbudget.service;

import ch.personalbudget.data.Rows.CreditRow;
import ch.personalbudget.data.Rows.DrawRow;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** When does a credit count in the budget? (payments fall on the last day of each month) */
class CreditServiceTest {

    // repayment starts 2030-03-01 and runs 12 months: last payment in February 2031
    private static final CreditRow CREDIT = credit(null);

    private static CreditRow credit(LocalDate paidOffOn) {
        return new CreditRow(1, 1, "Test", BigDecimal.ZERO, null, LocalDate.of(2030, 3, 1), 12, false, null, paidOffOn);
    }

    @Test
    void anUntouchedCreditStartsInTheMonthOfTheRepaymentStart() {
        assertThat(CreditService.countsOn(CREDIT, null, LocalDate.of(2030, 2, 28))).isFalse();
        assertThat(CreditService.countsOn(CREDIT, null, LocalDate.of(2030, 3, 1))).isTrue();
        assertThat(CreditService.countsOn(CREDIT, null, LocalDate.of(2030, 3, 31))).isTrue();
    }

    @Test
    void aCreditSwitchedOffStaysOffWhenItsRepaymentStarts() {
        assertThat(CreditService.countsOn(CREDIT, false, LocalDate.of(2030, 6, 15))).isFalse();
    }

    @Test
    void aCreditSwitchedOnCountsBeforeItsStart() {
        assertThat(CreditService.countsOn(CREDIT, true, LocalDate.of(2026, 1, 1))).isTrue();
    }

    @Test
    void aCreditIsFinishedAfterItsLastPaymentMonthWhateverTheSwitchSays() {
        assertThat(CreditService.countsOn(CREDIT, null, LocalDate.of(2031, 2, 28))).isTrue();
        assertThat(CreditService.finishedOn(CREDIT, LocalDate.of(2031, 2, 28))).isFalse();
        assertThat(CreditService.finishedOn(CREDIT, LocalDate.of(2031, 3, 1))).isTrue();
        assertThat(CreditService.countsOn(CREDIT, true, LocalDate.of(2031, 3, 1))).isFalse();
    }

    @Test
    void aCreditMarkedAsPaidOffIsFinishedAtOnce() {
        CreditRow paid = credit(LocalDate.of(2030, 5, 2));
        assertThat(CreditService.finishedOn(paid, LocalDate.of(2030, 5, 2))).isTrue();
        assertThat(CreditService.countsOn(paid, true, LocalDate.of(2030, 5, 2))).isFalse();
    }

    @Test
    void summaryUsesTheCreditCalculator() {
        var draws = List.of(new DrawRow(1, 1, LocalDate.of(2029, 3, 1), new BigDecimal("1200")));
        var summary = CreditService.summary(CREDIT, draws);
        assertThat(summary.monthlyPayment()).isEqualByComparingTo("100.00");
        assertThat(summary.months()).isEqualTo(12);
    }
}
