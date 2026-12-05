package ch.personalbudget.service;

import ch.personalbudget.data.Rows.DeductionRow;
import ch.personalbudget.data.Rows.EmployerRow;
import ch.personalbudget.data.Rows.SalaryChangeRow;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * What an employer pays on a given day: the start salary, then every raise or cut that is in effect, and the
 * deduction version that is valid on that day. A day before the first entry uses the first entry.
 */
public final class SalaryTimeline {

    private SalaryTimeline() {
    }

    /** The scenario year decides the day: today inside the year, else its last (past year) or first day (future year). */
    public static LocalDate referenceDay(int year, LocalDate today) {
        LocalDate first = LocalDate.of(year, 1, 1);
        LocalDate last = LocalDate.of(year, 12, 31);
        if (today.isBefore(first)) {
            return first;
        }
        return today.isAfter(last) ? last : today;
    }

    /** Monthly base gross on {@code day}. changes need not be sorted. */
    public static BigDecimal grossOn(EmployerRow employer, List<SalaryChangeRow> changes, LocalDate day) {
        return changes.stream()
                .filter(c -> !c.effectiveOn().isAfter(day) && !c.effectiveOn().isBefore(employer.startDate()))
                .max(Comparator.comparing(SalaryChangeRow::effectiveOn).thenComparing(SalaryChangeRow::id))
                .map(SalaryChangeRow::grossMonthly)
                .orElse(employer.baseGrossMonthly());
    }

    /** The version valid on {@code day}; the oldest one if the day is before all of them. Empty without versions. */
    public static Optional<DeductionRow> deductionOn(List<DeductionRow> versions, LocalDate day) {
        Optional<DeductionRow> valid = versions.stream().filter(d -> !d.validFrom().isAfter(day))
                .max(Comparator.comparing(DeductionRow::validFrom));
        return valid.isPresent() ? valid : versions.stream().min(Comparator.comparing(DeductionRow::validFrom));
    }
}
