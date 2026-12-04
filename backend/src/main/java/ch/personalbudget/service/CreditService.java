package ch.personalbudget.service;

import ch.personalbudget.calc.CreditCalculator;
import ch.personalbudget.calc.Money;
import ch.personalbudget.data.CreditRepo;
import ch.personalbudget.data.Rows.CreditRow;
import ch.personalbudget.data.Rows.DrawRow;
import ch.personalbudget.data.Rows.ScenarioCreditRow;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Credits of a user: runs the credit calculator and decides if a credit counts in a budget today.
 * Payments fall on the last day of each month, starting with the month of the repayment start.
 */
@Service
public class CreditService {

    private static final int API_SCALE = 4;

    public record Summary(BigDecimal totalDrawn, BigDecimal balanceAtStart, BigDecimal interestBeforeRepayment,
                          BigDecimal monthlyPayment, int months, BigDecimal totalPaid, BigDecimal totalInterest) {
    }

    /** finished: marked as paid off, or the month of the last payment is over. lastPayment is a month (2033-12). */
    public record CreditView(CreditRow credit, List<DrawRow> draws, boolean finished, String lastPayment,
                             Summary summary) {
    }

    /** A credit in one scenario. active null: it follows its dates; true or false: switched by hand. */
    public record BudgetCredit(CreditRow credit, Boolean active, boolean countsNow, String lastPayment,
                               Summary summary) {
    }

    private final CreditRepo credits;
    private final Clock clock;

    public CreditService(CreditRepo credits, Clock clock) {
        this.credits = credits;
        this.clock = clock;
    }

    /** Over for every budget: marked as paid off, or the month of its last payment has passed. */
    public static boolean finishedOn(CreditRow c, LocalDate day) {
        return c.paidOffOn() != null || YearMonth.from(day).isAfter(lastPayment(c));
    }

    /** A credit counts from the month its repayment starts, unless switched by hand, and never once it is finished. */
    public static boolean countsOn(CreditRow c, Boolean active, LocalDate day) {
        if (finishedOn(c, day)) {
            return false;
        }
        return active != null ? active : !YearMonth.from(day).isBefore(YearMonth.from(c.repaymentStart()));
    }

    private static YearMonth lastPayment(CreditRow c) {
        return YearMonth.from(c.repaymentStart()).plusMonths(c.runtimeMonths() - 1L);
    }

    public CreditView view(CreditRow c) {
        List<DrawRow> draws = credits.draws(c.id());
        return new CreditView(c, draws, finishedOn(c, LocalDate.now(clock)), lastPayment(c).toString(),
                summary(c, draws));
    }

    public List<CreditView> views(long userId) {
        return credits.list(userId).stream().map(this::view).toList();
    }

    /** The credits that were added to a scenario (by name), without the finished ones. */
    public List<BudgetCredit> ofScenario(long userId, long scenarioId) {
        LocalDate today = LocalDate.now(clock);
        Map<Long, ScenarioCreditRow> links = credits.ofScenario(scenarioId).stream()
                .collect(Collectors.toMap(ScenarioCreditRow::creditId, Function.identity()));
        return credits.list(userId).stream()
                .filter(c -> links.containsKey(c.id()) && !finishedOn(c, today))
                .map(c -> {
                    Boolean active = links.get(c.id()).active();
                    return new BudgetCredit(c, active, countsOn(c, active, today), lastPayment(c).toString(),
                            summary(c, credits.draws(c.id())));
                })
                .toList();
    }

    public List<CreditCalculator.CurvePoint> curve(CreditRow c) {
        return CreditCalculator.balanceCurve(toCalculation(c, credits.draws(c.id())));
    }

    /** Throws IllegalArgumentException if a draw lies after the repayment start. */
    public static Summary summary(CreditRow c, List<DrawRow> draws) {
        var r = CreditCalculator.calculate(toCalculation(c, draws));
        return new Summary(Money.round(r.totalDrawn(), API_SCALE), Money.round(r.balanceAtStart(), API_SCALE),
                Money.round(r.interestBeforeRepayment(), API_SCALE), r.monthlyPayment(), r.months(),
                Money.round(r.totalPaid(), API_SCALE), Money.round(r.totalInterest(), API_SCALE));
    }

    private static CreditCalculator.Credit toCalculation(CreditRow c, List<DrawRow> draws) {
        return new CreditCalculator.Credit(c.yearlyRate(), c.interestFrom(), c.repaymentStart(), c.runtimeMonths(),
                draws.stream().map(d -> new CreditCalculator.Draw(d.drawDate(), d.amount())).toList());
    }
}
