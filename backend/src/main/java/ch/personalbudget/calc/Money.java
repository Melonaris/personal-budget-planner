package ch.personalbudget.calc;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/** Exact decimal helpers. All money maths in the app goes through BigDecimal, never double. */
public final class Money {

    /** 34 significant digits: far more than needed, so rounding only happens where we ask for it. */
    public static final MathContext MC = new MathContext(34, RoundingMode.HALF_UP);
    public static final BigDecimal TWELVE = BigDecimal.valueOf(12);
    public static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private Money() {
    }

    public static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    public static BigDecimal bd(long value) {
        return BigDecimal.valueOf(value);
    }

    public static BigDecimal div(BigDecimal a, BigDecimal b) {
        return a.divide(b, MC);
    }

    /** Same as the spreadsheet's MROUND(value, step) for positive numbers: nearest multiple, .5 rounds up. */
    public static BigDecimal mround(BigDecimal value, BigDecimal step) {
        return value.divide(step, 0, RoundingMode.HALF_UP).multiply(step);
    }

    public static BigDecimal round(BigDecimal value, int scale) {
        return value.setScale(scale, RoundingMode.HALF_UP);
    }

    /** Same as the spreadsheet's ROUNDUP for positive numbers. */
    public static BigDecimal roundUp(BigDecimal value, int scale) {
        return value.setScale(scale, RoundingMode.CEILING);
    }
}
