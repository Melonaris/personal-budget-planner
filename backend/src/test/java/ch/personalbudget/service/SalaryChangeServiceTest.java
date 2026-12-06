package ch.personalbudget.service;

import ch.personalbudget.data.Rows.SalaryChangeRow;
import ch.personalbudget.service.SalaryChangeService.ChangeView;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The change of each log entry is measured against the previous entry of the same employer. */
class SalaryChangeServiceTest {

    private static SalaryChangeRow row(long id, Long employer, String date, String gross) {
        return new SalaryChangeRow(id, employer, LocalDate.parse(date), new BigDecimal(gross), null, null, null);
    }

    @Test
    void firstEntryHasNoChange() {
        ChangeView v = SalaryChangeService.withChanges(List.of(row(1, 7L, "2024-01-01", "5000"))).get(0);
        assertThat(v.previousGross()).isNull();
        assertThat(v.changeChf()).isNull();
        assertThat(v.changePercent()).isNull();
    }

    @Test
    void raiseIsShownInChfAndPercent() {
        List<ChangeView> views = SalaryChangeService.withChanges(List.of(
                row(1, 7L, "2024-01-01", "5000"), row(2, 7L, "2025-01-01", "5250")));
        assertThat(views.get(1).previousGross()).isEqualByComparingTo("5000");
        assertThat(views.get(1).changeChf()).isEqualByComparingTo("250");
        assertThat(views.get(1).changePercent()).isEqualByComparingTo("5.00");
    }

    @Test
    void aCutIsNegative() {
        List<ChangeView> views = SalaryChangeService.withChanges(List.of(
                row(1, 7L, "2024-01-01", "6000"), row(2, 7L, "2025-01-01", "5400")));
        assertThat(views.get(1).changeChf()).isEqualByComparingTo("-600");
        assertThat(views.get(1).changePercent()).isEqualByComparingTo("-10.00");
    }

    @Test
    void percentIsRoundedToTwoDecimals() {
        List<ChangeView> views = SalaryChangeService.withChanges(List.of(
                row(1, 7L, "2024-01-01", "6000"), row(2, 7L, "2025-01-01", "6100")));
        assertThat(views.get(1).changePercent()).isEqualByComparingTo("1.67");
    }

    @Test
    void eachEmployerHasItsOwnHistory() {
        List<ChangeView> views = SalaryChangeService.withChanges(List.of(
                row(1, 7L, "2024-01-01", "5000"),
                row(2, 8L, "2024-06-01", "8000"),
                row(3, 7L, "2025-01-01", "5500")));
        assertThat(views.get(1).previousGross()).isNull();
        assertThat(views.get(2).previousGross()).isEqualByComparingTo("5000");
    }

    @Test
    void entriesWithoutEmployerShareOneHistory() {
        List<ChangeView> views = SalaryChangeService.withChanges(List.of(
                row(1, null, "2024-01-01", "5000"), row(2, null, "2025-01-01", "5500")));
        assertThat(views.get(1).changePercent()).isEqualByComparingTo("10.00");
    }

    private static SalaryChangeRow pensum(long id, Long employer, String date, String gross, String percent) {
        return new SalaryChangeRow(id, employer, LocalDate.parse(date), new BigDecimal(gross), null,
                "PENSUM_REDUCTION", new BigDecimal(percent));
    }

    @Test
    void thePensumCarriesOverToEntriesWithoutOne() {
        SalaryChangeRow start = new SalaryChangeRow(0, 7L, LocalDate.parse("2024-01-01"), new BigDecimal("8000"),
                null, null, new BigDecimal("100"));
        List<ChangeView> views = SalaryChangeService.withChanges(List.of(start,
                pensum(1, 7L, "2025-01-01", "6400", "80"), row(2, 7L, "2026-01-01", "6600")));
        assertThat(views.get(0).employmentPercent()).isEqualByComparingTo("100");
        assertThat(views.get(1).employmentPercent()).isEqualByComparingTo("80");
        assertThat(views.get(2).employmentPercent()).isEqualByComparingTo("80");
    }

    @Test
    void thePensumIsKeptPerEmployer() {
        SalaryChangeRow a = new SalaryChangeRow(0, 7L, LocalDate.parse("2024-01-01"), new BigDecimal("8000"),
                null, null, new BigDecimal("60"));
        SalaryChangeRow b = new SalaryChangeRow(0, 8L, LocalDate.parse("2024-02-01"), new BigDecimal("5000"),
                null, null, new BigDecimal("100"));
        List<ChangeView> views = SalaryChangeService.withChanges(List.of(a, b, row(1, 8L, "2025-01-01", "5200")));
        assertThat(views.get(2).employmentPercent()).isEqualByComparingTo("100");
    }
}
