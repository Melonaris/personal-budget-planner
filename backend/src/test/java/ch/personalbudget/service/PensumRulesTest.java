package ch.personalbudget.service;

import ch.personalbudget.data.Rows.SalaryChangeRow;
import ch.personalbudget.service.PensumRules.Violation;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A Pensum increase must lie above and a reduction below the Pensum valid before it. */
class PensumRulesTest {

    private static final BigDecimal FULL = new BigDecimal("100");

    private static SalaryChangeRow change(long id, String date, String type, String percent) {
        return new SalaryChangeRow(id, 1L, LocalDate.parse(date), new BigDecimal("6000"), null, type,
                percent == null ? null : new BigDecimal(percent));
    }

    @Test
    void aReductionBelowTheStartPensumIsFine() {
        assertThat(PensumRules.firstViolation(FULL, List.of(change(1, "2025-01-01", "PENSUM_REDUCTION", "80"))))
                .isEmpty();
    }

    @Test
    void aReductionThatIsNotLowerIsRefused() {
        assertThat(PensumRules.firstViolation(FULL, List.of(change(1, "2025-01-01", "PENSUM_REDUCTION", "100"))))
                .contains(new Violation(1, "PENSUM_NOT_LOWER"));
    }

    @Test
    void anIncreaseThatIsNotHigherIsRefused() {
        assertThat(PensumRules.firstViolation(new BigDecimal("80"),
                List.of(change(1, "2025-01-01", "PENSUM_INCREASE", "80"))))
                .contains(new Violation(1, "PENSUM_NOT_HIGHER"));
    }

    @Test
    void theComparisonUsesThePensumValidJustBeforeTheEntry() {
        var entries = List.of(
                change(1, "2025-01-01", "PENSUM_REDUCTION", "60"),
                change(2, "2026-01-01", "PENSUM_INCREASE", "80"),
                change(3, "2027-01-01", "PENSUM_REDUCTION", "70"));
        assertThat(PensumRules.firstViolation(FULL, entries)).isEmpty();
    }

    @Test
    void entriesAreCheckedInTheOrderTheyTakeEffect() {
        // listed out of order: by date the increase to 90 comes after the reduction to 60
        var entries = List.of(
                change(2, "2026-01-01", "PENSUM_INCREASE", "90"),
                change(1, "2025-01-01", "PENSUM_REDUCTION", "60"));
        assertThat(PensumRules.firstViolation(FULL, entries)).isEmpty();
    }

    @Test
    void anEntryWithoutAPensumChangeLeavesThePensumAlone() {
        var entries = List.of(change(1, "2025-01-01", "RAISE", null),
                change(2, "2026-01-01", "PENSUM_REDUCTION", "90"));
        assertThat(PensumRules.firstViolation(FULL, entries)).isEmpty();
    }

    @Test
    void aLaterEntryBrokenByAnEarlierChangeIsFound() {
        // the reduction to 90 happens first, so a later "reduction" to 95 is no reduction any more
        var entries = List.of(change(1, "2025-01-01", "PENSUM_REDUCTION", "90"),
                change(2, "2026-01-01", "PENSUM_REDUCTION", "95"));
        assertThat(PensumRules.firstViolation(FULL, entries)).contains(new Violation(2, "PENSUM_NOT_LOWER"));
    }
}
