package ch.personalbudget.calc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import static ch.personalbudget.calc.Money.div;

/**
 * Credit with draws, a later repayment start and a monthly payment that clears the balance within the runtime.
 * Interest is charged once a year, on 31 December, on what is still owed that day (after the December payment):
 * always the full yearly rate, added to the debt. Before interestFrom (optional) there is none.
 */
public final class CreditCalculator {

    private CreditCalculator() {
    }

    public record Draw(LocalDate date, BigDecimal amount) {
    }

    /** interestFrom null: interest from the first draw. */
    public record Credit(BigDecimal yearlyRate, LocalDate interestFrom, LocalDate repaymentStart, int runtimeMonths,
                         List<Draw> draws) {

        /** The factor the debt grows by at the end of a month: 1, except at a year end with interest. */
        private BigDecimal growth(YearMonth month) {
            boolean charged = month.getMonth() == Month.DECEMBER
                    && (interestFrom == null || !month.isBefore(YearMonth.from(interestFrom)));
            return charged ? BigDecimal.ONE.add(yearlyRate) : BigDecimal.ONE;
        }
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
        YearMonth start = YearMonth.from(credit.repaymentStart());
        for (Draw d : credit.draws()) {
            if (YearMonth.from(d.date()).isAfter(start)) {
                throw new IllegalArgumentException("a draw lies after the start of the repayment: " + d.date());
            }
        }
        BigDecimal drawn = credit.draws().stream().map(Draw::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<CurvePoint> before = untilRepayment(credit);
        BigDecimal balance = before.isEmpty() ? BigDecimal.ZERO : before.getLast().balance();
        BigDecimal payment = monthlyPayment(credit, balance);

        List<Installment> schedule = new ArrayList<>();
        BigDecimal open = balance;
        BigDecimal paid = BigDecimal.ZERO;
        int month = 0;
        while (open.signum() > 0 && month < credit.runtimeMonths()) {
            BigDecimal pay = payment.min(open);
            BigDecimal left = open.subtract(pay);
            open = left.multiply(credit.growth(start.plusMonths(month)), Money.MC);
            paid = paid.add(pay);
            month++;
            schedule.add(new Installment(month, pay, open.subtract(left), open));
        }
        return new Result(drawn, balance, balance.subtract(drawn), payment, month, paid,
                paid.subtract(drawn), schedule);
    }

    /** Balance at the beginning of a month. */
    public record CurvePoint(YearMonth month, BigDecimal balance) {
    }

    /**
     * Balance curve for a chart: from the month of the first draw the debt grows at every year end until the repayment
     * starts (the point of that month is the balance at start), then it falls with the monthly payments to 0.
     */
    public static List<CurvePoint> balanceCurve(Credit credit) {
        if (credit.draws().isEmpty()) {
            return List.of();
        }
        YearMonth start = YearMonth.from(credit.repaymentStart());
        List<CurvePoint> points = untilRepayment(credit);
        for (Installment inst : calculate(credit).schedule()) {
            points.add(new CurvePoint(start.plusMonths(inst.month()), inst.balance()));
        }
        return points;
    }

    /** Balance of every month from the first draw to the repayment start, with the draws of that month. */
    private static List<CurvePoint> untilRepayment(Credit credit) {
        List<CurvePoint> points = new ArrayList<>();
        YearMonth start = YearMonth.from(credit.repaymentStart());
        YearMonth first = credit.draws().stream().map(d -> YearMonth.from(d.date())).min(YearMonth::compareTo)
                .orElse(null);
        BigDecimal balance = BigDecimal.ZERO;
        for (YearMonth m = first; m != null && !m.isAfter(start); m = m.plusMonths(1)) {
            for (Draw d : credit.draws()) {
                if (YearMonth.from(d.date()).equals(m)) {
                    balance = balance.add(d.amount());
                }
            }
            points.add(new CurvePoint(m, balance));
            balance = balance.multiply(credit.growth(m), Money.MC);
        }
        return points;
    }

    /**
     * The payment that leaves nothing after the last month: the balance, and every payment, each grown by the
     * interest that follows it until then, are equal. Rounded up to 0.01 like the spreadsheet's ROUNDUP(.., 2).
     */
    private static BigDecimal monthlyPayment(Credit credit, BigDecimal balance) {
        YearMonth start = YearMonth.from(credit.repaymentStart());
        BigDecimal growth = BigDecimal.ONE;
        BigDecimal payments = BigDecimal.ONE;
        for (int month = credit.runtimeMonths() - 2; month >= 0; month--) {
            growth = growth.multiply(credit.growth(start.plusMonths(month)), Money.MC);
            payments = payments.add(growth);
        }
        return Money.roundUp(div(balance.multiply(growth, Money.MC), payments), 2);
    }
}
