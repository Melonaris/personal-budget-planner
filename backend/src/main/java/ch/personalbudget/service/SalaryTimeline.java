package ch.personalbudget.service;

import ch.personalbudget.data.Rows.BonusRow;
import ch.personalbudget.data.Rows.DeductionRow;
import ch.personalbudget.data.Rows.EmployerRow;
import ch.personalbudget.data.Rows.SalaryChangeRow;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * What an employer pays on a given day: the start salary, then every raise or cut that is in effect, the
 * deduction version and the bonus version that are valid on that day. A day before the first salary entry or
 * deduction version uses the first one; a day before the first bonus version has no bonus.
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

    /** Monthly bonus on {@code day}: 0 if the employer has it switched off or no version has started yet. */
    public static BigDecimal bonusOn(EmployerRow employer, List<BonusRow> versions, LocalDate day) {
        if (!employer.hasMonthlyBonus()) {
            return BigDecimal.ZERO;
        }
        return versions.stream().filter(b -> !b.validFrom().isAfter(day))
                .max(Comparator.comparing(BonusRow::validFrom))
                .map(BonusRow::amount)
                .orElse(BigDecimal.ZERO);
    }

    /** The version valid on {@code day}; the oldest one if the day is before all of them. Empty without versions. */
    public static Optional<DeductionRow> deductionOn(List<DeductionRow> versions, LocalDate day) {
        Optional<DeductionRow> valid = versions.stream().filter(d -> !d.validFrom().isAfter(day))
                .max(Comparator.comparing(DeductionRow::validFrom));
        return valid.isPresent() ? valid : versions.stream().min(Comparator.comparing(DeductionRow::validFrom));
    }
}
