package ch.personalbudget.service;

import ch.personalbudget.data.Rows.BonusRow;
import ch.personalbudget.data.Rows.DeductionRow;
import ch.personalbudget.data.Rows.EmployerRow;
import ch.personalbudget.data.Rows.SalaryChangeRow;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Which salary and which deductions apply on a given day. */
class SalaryTimelineTest {

    private static final EmployerRow EMPLOYER = new EmployerRow(1, "Acme", true, LocalDate.of(2021, 4, 1), null,
            new BigDecimal("7200"), false, 12, List.of(), true, new BigDecimal("100"));

    private static SalaryChangeRow change(long id, String date, String gross) {
        return new SalaryChangeRow(id, 1L, LocalDate.parse(date), new BigDecimal(gross), null, null, null);
    }

    private static DeductionRow deduction(long id, String from, String pk) {
        return new DeductionRow(id, 1, LocalDate.parse(from), new BigDecimal("0.053"), new BigDecimal("0.011"),
                new BigDecimal("0.0066"), new BigDecimal(pk));
    }

    @Test
    void theStartSalaryAppliesUntilTheFirstChange() {
        var changes = List.of(change(1, "2022-01-01", "7500"));
        assertThat(SalaryTimeline.grossOn(EMPLOYER, changes, LocalDate.of(2021, 12, 31))).isEqualByComparingTo("7200");
        assertThat(SalaryTimeline.grossOn(EMPLOYER, changes, LocalDate.of(2022, 1, 1))).isEqualByComparingTo("7500");
    }

    @Test
    void theLatestChangeInEffectWinsWhateverTheOrder() {
        var changes = List.of(change(2, "2024-01-01", "8000"), change(1, "2022-01-01", "7500"),
                change(3, "2026-01-01", "7800"));
        assertThat(SalaryTimeline.grossOn(EMPLOYER, changes, LocalDate.of(2025, 6, 1))).isEqualByComparingTo("8000");
        assertThat(SalaryTimeline.grossOn(EMPLOYER, changes, LocalDate.of(2026, 6, 1))).isEqualByComparingTo("7800");
    }

    @Test
    void aChangeBeforeTheEntryDateIsIgnored() {
        var changes = List.of(change(1, "2020-01-01", "9999"));
        assertThat(SalaryTimeline.grossOn(EMPLOYER, changes, LocalDate.of(2022, 1, 1))).isEqualByComparingTo("7200");
    }

    @Test
    void theDeductionVersionValidOnTheDayIsUsed() {
        var versions = List.of(deduction(1, "2021-04-01", "480"), deduction(2, "2025-03-14", "540"));
        assertThat(SalaryTimeline.deductionOn(versions, LocalDate.of(2025, 3, 13)).orElseThrow().pkMonthly())
                .isEqualByComparingTo("480");
        assertThat(SalaryTimeline.deductionOn(versions, LocalDate.of(2025, 3, 14)).orElseThrow().pkMonthly())
                .isEqualByComparingTo("540");
    }

    @Test
    void aDayBeforeAllVersionsUsesTheOldestOne() {
        var versions = List.of(deduction(1, "2021-04-01", "480"));
        assertThat(SalaryTimeline.deductionOn(versions, LocalDate.of(2020, 1, 1)).orElseThrow().pkMonthly())
                .isEqualByComparingTo("480");
        assertThat(SalaryTimeline.deductionOn(List.of(), LocalDate.of(2020, 1, 1))).isEmpty();
    }

    private static BonusRow bonus(long id, String from, String amount) {
        return new BonusRow(id, 1, LocalDate.parse(from), new BigDecimal(amount));
    }

    @Test
    void theBonusVersionValidOnTheDayIsUsedAndThereIsNoneBeforeTheFirst() {
        var versions = List.of(bonus(2, "2025-03-01", "90"), bonus(1, "2022-01-01", "80.60"));
        assertThat(SalaryTimeline.bonusOn(EMPLOYER, versions, LocalDate.of(2021, 12, 31))).isEqualByComparingTo("0");
        assertThat(SalaryTimeline.bonusOn(EMPLOYER, versions, LocalDate.of(2022, 1, 1))).isEqualByComparingTo("80.60");
        assertThat(SalaryTimeline.bonusOn(EMPLOYER, versions, LocalDate.of(2025, 2, 28))).isEqualByComparingTo("80.60");
        assertThat(SalaryTimeline.bonusOn(EMPLOYER, versions, LocalDate.of(2025, 3, 1))).isEqualByComparingTo("90");
        assertThat(SalaryTimeline.bonusOn(EMPLOYER, List.of(), LocalDate.of(2025, 3, 1))).isEqualByComparingTo("0");
    }

    @Test
    void noBonusCountsWhileItIsSwitchedOff() {
        var off = new EmployerRow(1, "Acme", true, LocalDate.of(2021, 4, 1), null, new BigDecimal("7200"), false,
                12, List.of(), false, new BigDecimal("100"));
        assertThat(SalaryTimeline.bonusOn(off, List.of(bonus(1, "2022-01-01", "80.60")), LocalDate.of(2026, 1, 1)))
                .isEqualByComparingTo("0");
    }

    @Test
    void theReferenceDayOfAScenarioYear() {
        LocalDate today = LocalDate.of(2026, 12, 4);
        assertThat(SalaryTimeline.referenceDay(2026, today)).isEqualTo(today);
        assertThat(SalaryTimeline.referenceDay(2025, today)).isEqualTo(LocalDate.of(2025, 12, 31));
        assertThat(SalaryTimeline.referenceDay(2027, today)).isEqualTo(LocalDate.of(2027, 1, 1));
    }
}
