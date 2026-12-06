package ch.personalbudget.calc;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Wealth tax of a household for one municipality and year: wealth steps (20'000, 40'000, ...) with the yearly tax at
 * each step. Wealth 0 is always 0 and has no row.
 *
 * <p>The lookup takes the closest higher step (wealth is rounded up to the next step). Above the last step the table
 * is continued with the slope of its last two steps; that result is flagged, because it is calculated and not a
 * value of the table.
 */
public record WealthTaxTable(List<Row> rows) {

    public record Row(BigDecimal wealth, BigDecimal tax) {
    }

    /** tax is the yearly wealth tax; calculated is true if the wealth is above the last step of the table. */
    public record Lookup(BigDecimal tax, boolean calculated) {
    }

    public WealthTaxTable {
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("wealth table is empty");
        }
        for (int i = 1; i < rows.size(); i++) {
            if (rows.get(i).wealth().compareTo(rows.get(i - 1).wealth()) <= 0) {
                throw new IllegalArgumentException("wealth table must be sorted ascending by wealth");
            }
        }
    }

    public BigDecimal highest() {
        return rows.get(rows.size() - 1).wealth();
    }

    public Lookup lookup(BigDecimal wealth) {
        if (wealth.signum() <= 0) {
            return new Lookup(BigDecimal.ZERO, false);
        }
        for (Row row : rows) {
            if (row.wealth().compareTo(wealth) >= 0) {
                return new Lookup(row.tax(), false);
            }
        }
        Row last = rows.get(rows.size() - 1);
        if (rows.size() < 2) {
            return new Lookup(last.tax(), true); // no slope to continue with
        }
        Row before = rows.get(rows.size() - 2);
        BigDecimal step = last.wealth().subtract(before.wealth());
        BigDecimal slope = last.tax().subtract(before.tax());
        // the steps beyond the last one, rounded up like every other lookup
        BigDecimal beyond = wealth.subtract(last.wealth()).divide(step, 0, RoundingMode.CEILING);
        return new Lookup(last.tax().add(slope.multiply(beyond)), true);
    }
}
