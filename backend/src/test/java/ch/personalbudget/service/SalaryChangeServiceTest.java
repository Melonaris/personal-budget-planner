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
        return new SalaryChangeRow(id, 1, employer, LocalDate.parse(date), new BigDecimal(gross), null, null);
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
}
