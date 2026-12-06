package ch.personalbudget.service;

import ch.personalbudget.data.Rows.SalaryChangeRow;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * The employment percentage (Pensum) over time: the employer's starting Pensum, then every entry that sets a new one.
 * A Pensum increase must lie above and a reduction below the Pensum valid just before it.
 */
public final class PensumRules {

    public static final String INCREASE = "PENSUM_INCREASE";
    public static final String REDUCTION = "PENSUM_REDUCTION";

    /** The first entry that breaks the rule and the error code to report for it. */
    public record Violation(long changeId, String code) {
    }

    private PensumRules() {
    }

    public static boolean isPensumChange(String changeType) {
        return INCREASE.equals(changeType) || REDUCTION.equals(changeType);
    }

    /**
     * Checks all entries of one employer in the order they take effect (date, then id). A Pensum change has to move
     * the Pensum in its direction. Entries of other types leave it as it is.
     */
    public static Optional<Violation> firstViolation(BigDecimal startPercent, List<SalaryChangeRow> changes) {
        BigDecimal current = startPercent;
        for (SalaryChangeRow c : changes.stream()
                .sorted(Comparator.comparing(SalaryChangeRow::effectiveOn).thenComparing(SalaryChangeRow::id))
                .toList()) {
            if (!isPensumChange(c.changeType())) {
                continue;
            }
            int cmp = c.employmentPercent().compareTo(current);
            if (INCREASE.equals(c.changeType()) && cmp <= 0) {
                return Optional.of(new Violation(c.id(), "PENSUM_NOT_HIGHER"));
            }
            if (REDUCTION.equals(c.changeType()) && cmp >= 0) {
                return Optional.of(new Violation(c.id(), "PENSUM_NOT_LOWER"));
            }
            current = c.employmentPercent();
        }
        return Optional.empty();
    }
}
