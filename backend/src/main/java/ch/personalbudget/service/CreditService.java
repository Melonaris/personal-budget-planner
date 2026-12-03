package ch.personalbudget.service;

import ch.personalbudget.calc.CreditCalculator;
import ch.personalbudget.calc.Money;
import ch.personalbudget.data.Rows.CreditRow;
import ch.personalbudget.data.Rows.DrawRow;
import ch.personalbudget.data.ScenarioRepo;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * Credits of a scenario: runs the credit calculator and decides if a credit counts in the budget today.
 * Payments fall on the last day of each month, starting with the month of the repayment start.
 */
@Service
public class CreditService {

    private static final int API_SCALE = 4;

    public record Summary(BigDecimal totalDrawn, BigDecimal balanceAtStart, BigDecimal interestBeforeRepayment,
                          BigDecimal monthlyPayment, int months, BigDecimal totalPaid, BigDecimal totalInterest) {
    }

    public record CreditView(CreditRow credit, List<DrawRow> draws, boolean countsNow, Summary summary) {
    }

    private final ScenarioRepo scenarios;
    private final Clock clock;

    public CreditService(ScenarioRepo scenarios, Clock clock) {
        this.scenarios = scenarios;
        this.clock = clock;
    }

    /**
     * A credit counts when it is switched on, or (with auto-activation) from the month its repayment starts,
     * and never after its last payment.
     */
    public static boolean countsOn(CreditRow c, LocalDate today) {
        YearMonth start = YearMonth.from(c.repaymentStart());
        YearMonth last = start.plusMonths(c.runtimeMonths() - 1L);
        if (YearMonth.from(today).isAfter(last)) {
            return false;
        }
        return c.active() || (c.autoActivate() && !YearMonth.from(today).isBefore(start));
    }

    public CreditView view(CreditRow c) {
        List<DrawRow> draws = scenarios.draws(c.id());
        return new CreditView(c, draws, countsOn(c, LocalDate.now(clock)), summary(c, draws));
    }

    public List<CreditView> views(long scenarioId) {
        return scenarios.credits(scenarioId).stream().map(this::view).toList();
    }

    /** Throws IllegalArgumentException if a draw lies after the repayment start. */
    public static Summary summary(CreditRow c, List<DrawRow> draws) {
        var credit = new CreditCalculator.Credit(c.yearlyRate(),
                c.repaymentStart(), c.runtimeMonths(),
                draws.stream().map(d -> new CreditCalculator.Draw(d.drawDate(), d.amount())).toList());
        var r = CreditCalculator.calculate(credit);
        return new Summary(Money.round(r.totalDrawn(), API_SCALE), Money.round(r.balanceAtStart(), API_SCALE),
                Money.round(r.interestBeforeRepayment(), API_SCALE), r.monthlyPayment(), r.months(),
                Money.round(r.totalPaid(), API_SCALE), Money.round(r.totalInterest(), API_SCALE));
    }
}
