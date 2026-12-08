package ch.personalbudget.calc;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Target share of a group, a position or the savings: a value (what is measured) must be at least or at most a
 * whole percentage of a base. Exactly on target counts as met.
 * <p>
 * The check compares the amounts themselves ({@code value >= percent % of base}), never the rounded percentage.
 * The shown percentage is rounded down for "at least" and up for "at most", so it never reads as the target while
 * the check says it is missed.
 */
public final class ShareTarget {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal INT_MIN = BigDecimal.valueOf(Integer.MIN_VALUE);
    private static final BigDecimal INT_MAX = BigDecimal.valueOf(Integer.MAX_VALUE);

    /** What the target is a share of: the necessary sum, net after taxes, net or gross income (all monthly). */
    public enum Base { NECESSARY, NET_AFTER_TAX, NET, GROSS }

    public enum Mode { AT_LEAST, AT_MOST }

    /**
     * MET or MISSED; PENDING while value or base is not known yet (no tax); UNCHECKED when the base is the
     * necessary sum and there is none.
     */
    public enum Status { MET, MISSED, PENDING, UNCHECKED }

    /** percent: the share as shown, null when it cannot be given (base unknown, zero or negative). */
    public record Check(Status status, Integer percent) {
    }

    private ShareTarget() {
    }

    /**
     * value and base are monthly amounts; null means not known yet. A base of zero or below has no percentage, but
     * is still checked like any other (only "at least 0" or less passes then), except the necessary sum: without
     * necessary positions there is nothing to measure against.
     */
    public static Check check(BigDecimal value, BigDecimal base, int targetPercent, Base kind, Mode mode) {
        if (value == null || base == null) {
            return new Check(Status.PENDING, null);
        }
        if (kind == Base.NECESSARY && base.signum() <= 0) {
            return new Check(Status.UNCHECKED, null);
        }
        BigDecimal scaledValue = value.multiply(HUNDRED);
        BigDecimal scaledTarget = base.multiply(BigDecimal.valueOf(targetPercent));
        int cmp = scaledValue.compareTo(scaledTarget);
        boolean met = mode == Mode.AT_LEAST ? cmp >= 0 : cmp <= 0;
        Integer shown = base.signum() > 0
                ? scaledValue.divide(base, 0, mode == Mode.AT_LEAST ? RoundingMode.FLOOR : RoundingMode.CEILING)
                .max(INT_MIN).min(INT_MAX).intValueExact()
                : null;
        return new Check(met ? Status.MET : Status.MISSED, shown);
    }
}
