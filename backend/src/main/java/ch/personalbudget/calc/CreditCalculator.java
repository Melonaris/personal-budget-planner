package ch.personalbudget.calc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static ch.personalbudget.calc.Money.TWELVE;
import static ch.personalbudget.calc.Money.div;

/**
 * Credit with draws, interest from the draw date (compounded monthly, rate / 12),
 * repayment starting later, and a monthly payment that clears the balance within the runtime.
 */
public final class CreditCalculator {

    private CreditCalculator() {
    }

    public record Draw(LocalDate date, BigDecimal amount) {
    }

    public record Credit(BigDecimal yearlyRate, LocalDate repaymentStart, int runtimeMonths, List<Draw> draws) {
    }

    public record Installment(int month, BigDecimal payment, BigDecimal interest, BigDecimal balance) {
    }

    public record Result(BigDecimal totalDrawn, BigDecimal balanceAtStart, BigDecimal interestBeforeRepayment,
                         BigDecimal monthlyPayment, int months, BigDecimal totalPaid, BigDecimal totalInterest,
                         List<Installment> schedule) {
    }

    public static Result calculate(Credit credit) {
        if (credit.runtimeMonths() <= 0) {
            throw new IllegalArgumentException("runtime must be > 0 months");
        }
        BigDecimal i = div(credit.yearlyRate(), TWELVE);
        YearMonth start = YearMonth.from(credit.repaymentStart());

        BigDecimal drawn = BigDecimal.ZERO;
        BigDecimal balance = BigDecimal.ZERO;
        for (Draw d : credit.draws()) {
            int months = (int) ChronoUnit.MONTHS.between(YearMonth.from(d.date()), start);
            if (months < 0) {
                throw new IllegalArgumentException("a draw lies after the start of the repayment: " + d.date());
            }
            drawn = drawn.add(d.amount());
            balance = balance.add(d.amount().multiply(BigDecimal.ONE.add(i).pow(months, Money.MC), Money.MC));
        }

        BigDecimal payment = monthlyPayment(balance, i, credit.runtimeMonths());

        List<Installment> schedule = new ArrayList<>();
        BigDecimal open = balance;
        BigDecimal paid = BigDecimal.ZERO;
        int month = 0;
        while (open.signum() > 0 && month < credit.runtimeMonths() + 1) {
            month++;
            BigDecimal interest = open.multiply(i);
            BigDecimal due = open.add(interest);
            BigDecimal pay = payment.min(due);
            open = due.subtract(pay);
            paid = paid.add(pay);
            schedule.add(new Installment(month, pay, interest, open));
        }
        return new Result(drawn, balance, balance.subtract(drawn), payment, month, paid,
                paid.subtract(drawn), schedule);
    }

    /** Balance at the beginning of a month. */
    public record CurvePoint(YearMonth month, BigDecimal balance) {
    }

    /**
     * Balance curve for a chart: from the month of the first draw the debt grows with interest until the repayment
     * starts (the point of that month is the balance at start), then it falls with every monthly payment to 0.
     */
    public static List<CurvePoint> balanceCurve(Credit credit) {
        if (credit.draws().isEmpty()) {
            return List.of();
        }
        Result result = calculate(credit);
        BigDecimal i = div(credit.yearlyRate(), TWELVE);
        YearMonth start = YearMonth.from(credit.repaymentStart());
        YearMonth first = credit.draws().stream().map(d -> YearMonth.from(d.date())).min(YearMonth::compareTo)
                .orElseThrow();

        List<CurvePoint> points = new ArrayList<>();
        for (YearMonth m = first; !m.isAfter(start); m = m.plusMonths(1)) {
            BigDecimal balance = BigDecimal.ZERO;
            for (Draw d : credit.draws()) {
                YearMonth drawMonth = YearMonth.from(d.date());
                if (!drawMonth.isAfter(m)) {
                    int months = (int) ChronoUnit.MONTHS.between(drawMonth, m);
                    balance = balance.add(d.amount().multiply(BigDecimal.ONE.add(i).pow(months, Money.MC), Money.MC));
                }
            }
            points.add(new CurvePoint(m, balance));
        }
        for (Installment inst : result.schedule()) {
            points.add(new CurvePoint(start.plusMonths(inst.month()), inst.balance()));
        }
        return points;
    }

    /** payment = B * i / (1 - (1+i)^-n), rounded up to 0.01 like the spreadsheet's ROUNDUP(.., 2). */
    public static BigDecimal monthlyPayment(BigDecimal balance, BigDecimal monthlyRate, int months) {
        if (balance.signum() == 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        BigDecimal exact;
        if (monthlyRate.signum() == 0) {
            exact = div(balance, BigDecimal.valueOf(months));
        } else {
            BigDecimal growth = BigDecimal.ONE.add(monthlyRate).pow(months, Money.MC);
            BigDecimal factor = BigDecimal.ONE.subtract(div(BigDecimal.ONE, growth));
            exact = div(balance.multiply(monthlyRate), factor);
        }
        return Money.roundUp(exact, 2);
    }
}
