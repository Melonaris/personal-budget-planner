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

    private static CreditRow credit(boolean active, boolean auto) {
        // repayment starts 2030-03-01 and runs 12 months: last payment in February 2031
        return new CreditRow(1, 1, "Test", BigDecimal.ZERO, LocalDate.of(2030, 3, 1), 12, active, auto, false, null);
    }

    @Test
    void inactiveCreditWithAutoActivationStartsInTheMonthOfTheRepaymentStart() {
        CreditRow c = credit(false, true);
        assertThat(CreditService.countsOn(c, LocalDate.of(2030, 2, 28))).isFalse();
        assertThat(CreditService.countsOn(c, LocalDate.of(2030, 3, 1))).isTrue();
        assertThat(CreditService.countsOn(c, LocalDate.of(2030, 3, 31))).isTrue();
    }

    @Test
    void inactiveCreditWithoutAutoActivationNeverCounts() {
        assertThat(CreditService.countsOn(credit(false, false), LocalDate.of(2030, 6, 15))).isFalse();
    }

    @Test
    void manuallyActivatedCreditCountsBeforeItsStart() {
        assertThat(CreditService.countsOn(credit(true, false), LocalDate.of(2026, 1, 1))).isTrue();
    }

    @Test
    void creditStopsCountingAfterItsLastPaymentMonth() {
        CreditRow c = credit(true, true);
        assertThat(CreditService.countsOn(c, LocalDate.of(2031, 2, 28))).isTrue();
        assertThat(CreditService.countsOn(c, LocalDate.of(2031, 3, 1))).isFalse();
    }

    @Test
    void summaryUsesTheCreditCalculator() {
        CreditRow c = credit(false, true);
        var draws = List.of(new DrawRow(1, 1, LocalDate.of(2029, 3, 1), new BigDecimal("1200")));
        var summary = CreditService.summary(c, draws);
        assertThat(summary.monthlyPayment()).isEqualByComparingTo("100.00");
        assertThat(summary.months()).isEqualTo(12);
    }
}
