package ch.personalbudget.calc;

import ch.personalbudget.calc.CreditCalculator.Credit;
import ch.personalbudget.calc.CreditCalculator.CurvePoint;
import ch.personalbudget.calc.CreditCalculator.Draw;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CreditCurveTest {

    private static Credit credit(String rate, int runtime, Draw... draws) {
        return new Credit(new BigDecimal(rate), null, LocalDate.of(2030, 1, 1), runtime, List.of(draws));
    }

    private static Draw draw(String date, String amount) {
        return new Draw(LocalDate.parse(date), new BigDecimal(amount));
    }

    @Test
    void withoutDrawsThereIsNoCurve() {
        assertThat(CreditCalculator.balanceCurve(credit("0.01", 12))).isEmpty();
    }

    @Test
    void zeroInterestStaysFlatUntilRepaymentThenFallsLinearlyToZero() {
        List<CurvePoint> curve = CreditCalculator.balanceCurve(credit("0", 12, draw("2029-11-15", "12000")));
        // Nov 2029, Dec 2029, Jan 2030 (start) at 12000, then 12 payments of 1000
        assertThat(curve.get(0).month()).isEqualTo(YearMonth.of(2029, 11));
        assertThat(curve.get(2).month()).isEqualTo(YearMonth.of(2030, 1));
        assertThat(curve.get(2).balance()).isEqualByComparingTo("12000");
        assertThat(curve.get(3).balance()).isEqualByComparingTo("11000");
        assertThat(curve.get(curve.size() - 1).month()).isEqualTo(YearMonth.of(2031, 1));
        assertThat(curve.get(curve.size() - 1).balance()).isEqualByComparingTo("0");
    }

    @Test
    void balanceAtRepaymentStartMatchesTheCalculator() {
        Credit c = credit("0.007", 120, draw("2025-01-10", "24000"), draw("2026-01-10", "6000"));
        List<CurvePoint> curve = CreditCalculator.balanceCurve(c);
        CurvePoint atStart = curve.stream().filter(p -> p.month().equals(YearMonth.of(2030, 1))).findFirst().orElseThrow();
        assertThat(atStart.balance()).isEqualByComparingTo(CreditCalculator.calculate(c).balanceAtStart());
    }

    @Test
    void debtGrowsOnlyAtTheYearEndsBeforeTheRepaymentAndFallsAfterIt() {
        List<CurvePoint> curve = CreditCalculator.balanceCurve(credit("0.05", 24, draw("2028-01-10", "10000")));
        YearMonth start = YearMonth.of(2030, 1);
        for (int k = 1; k < curve.size(); k++) {
            BigDecimal before = curve.get(k - 1).balance();
            BigDecimal now = curve.get(k).balance();
            if (!curve.get(k).month().isAfter(start)) {
                // the interest of 31 December shows in the balance of January
                assertThat(now.compareTo(before)).isEqualTo(curve.get(k).month().getMonthValue() == 1 ? 1 : 0);
            } else {
                assertThat(now).isLessThan(before);
            }
        }
        assertThat(curve.get(curve.size() - 1).balance()).isEqualByComparingTo("0");
    }

    @Test
    void aLaterDrawJoinsTheBalanceInItsOwnMonth() {
        List<CurvePoint> curve = CreditCalculator.balanceCurve(
                credit("0", 12, draw("2029-10-01", "1000"), draw("2029-12-20", "500")));
        assertThat(curve.get(0).balance()).isEqualByComparingTo("1000");   // Oct
        assertThat(curve.get(1).balance()).isEqualByComparingTo("1000");   // Nov
        assertThat(curve.get(2).balance()).isEqualByComparingTo("1500");   // Dec
    }
}
