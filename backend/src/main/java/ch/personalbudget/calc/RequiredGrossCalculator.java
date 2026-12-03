package ch.personalbudget.calc;

import ch.personalbudget.calc.Model.TaxTable;

import java.math.BigDecimal;

import static ch.personalbudget.calc.Money.HUNDRED;
import static ch.personalbudget.calc.Money.TWELVE;
import static ch.personalbudget.calc.Money.bd;
import static ch.personalbudget.calc.Money.div;

/**
 * "Which gross salary do I need?" (spreadsheet sheets MIN Budget and Budget Calculator).
 * Tax depends on the net income (tax tables are keyed by net) and the wanted result depends on tax, so it is
 * solved by repeating a fixed number of rounds.
 */
public final class RequiredGrossCalculator {

    /** The spreadsheet repeats exactly 10 times (rows 5 to 15). */
    public static final int ROUNDS = 10;
    private static final BigDecimal SETTLED = bd("0.005");

    private RequiredGrossCalculator() {
    }

    public record Result(BigDecimal grossMonthly, BigDecimal grossYearly, BigDecimal taxYearly, boolean settled) {
    }

    /** MIN Budget target: costs are 80 % of the disposable income, so 20 % can be saved. */
    public static BigDecimal targetFromCosts(BigDecimal costsTotal) {
        return div(costsTotal, bd(80)).multiply(HUNDRED);
    }

    /**
     * @param targetDisposable wanted monthly income after deductions and tax
     * @param pk               fixed monthly pension fund contribution
     * @param deductionRate    AHV + ALV + NBU as one rate
     * @param safetyMargin     added on top of the tax (spreadsheet: 3 %)
     */
    public static Result solve(BigDecimal targetDisposable, BigDecimal pk, BigDecimal deductionRate,
                               BigDecimal safetyMargin, TaxTable table) {
        // The spreadsheet stores PK as a negative number, so its "(goal - PK)" really means goal + PK:
        // the gross must also cover the pension contribution.
        BigDecimal base = targetDisposable.add(pk);
        BigDecimal keep = BigDecimal.ONE.subtract(deductionRate);
        BigDecimal gross = div(base, keep);
        BigDecimal previous = gross;
        for (int round = 0; round < ROUNDS; round++) {
            BigDecimal tax = taxWithMargin(gross, keep, pk, safetyMargin, table);
            previous = gross;
            gross = div(base.add(div(tax, TWELVE)), keep);
        }
        BigDecimal yearly = gross.multiply(TWELVE);
        BigDecimal tax = taxWithMargin(gross, keep, pk, safetyMargin, table);
        boolean settled = gross.subtract(previous).abs().compareTo(SETTLED) < 0;
        return new Result(gross, yearly, tax, settled);
    }

    private static BigDecimal taxWithMargin(BigDecimal grossMonthly, BigDecimal keep, BigDecimal pk,
                                            BigDecimal margin, TaxTable table) {
        BigDecimal netYearly = grossMonthly.multiply(keep).subtract(pk).multiply(TWELVE);
        BigDecimal tax = table.lookup(netYearly).tax();
        return tax.multiply(BigDecimal.ONE.add(margin));
    }
}
