package ch.personalbudget.service;

import ch.personalbudget.calc.Money;
import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.SalaryChangeRow;
import ch.personalbudget.data.SalaryChangeRepo;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The salary history: per employer the start salary (the first entry, id 0, start = true) followed by every raise
 * or cut, each with the change against the previous entry of the same employer.
 */
@Service
public class SalaryChangeService {

    /**
     * The change fields are null for the first entry of an employer. start = the entry is the start salary.
     * employmentPercent is the Pensum that applies from this entry on (an entry without one keeps the last).
     */
    public record ChangeView(SalaryChangeRow change, boolean start, BigDecimal previousGross, BigDecimal changeChf,
                             BigDecimal changePercent, BigDecimal employmentPercent) {
    }

    /** Id of the synthetic row that stands for an employer's start salary (real ids start at 1). */
    public static final long START_ID = 0;

    private final SalaryChangeRepo repo;
    private final PeopleRepo people;

    public SalaryChangeService(SalaryChangeRepo repo, PeopleRepo people) {
        this.repo = repo;
        this.people = people;
    }

    public List<ChangeView> views() {
        List<SalaryChangeRow> rows = new ArrayList<>(repo.list());
        for (var e : people.employers()) {
            rows.add(new SalaryChangeRow(START_ID, e.id(), e.startDate(), e.baseGrossMonthly(), null, null,
                    e.employmentPercent()));
        }
        rows.sort(Comparator.comparing(SalaryChangeRow::effectiveOn)
                .thenComparing(r -> r.id() != START_ID).thenComparing(SalaryChangeRow::id));
        return withChanges(rows);
    }

    /** rows must be sorted by date. Entries without employer form one group of their own. */
    public static List<ChangeView> withChanges(List<SalaryChangeRow> rows) {
        List<ChangeView> result = new ArrayList<>();
        Map<Long, BigDecimal> percents = new HashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            SalaryChangeRow row = rows.get(i);
            SalaryChangeRow previous = null;
            BigDecimal percent = row.employmentPercent() != null ? row.employmentPercent()
                    : percents.getOrDefault(row.employerId(), Money.HUNDRED);
            percents.put(row.employerId(), percent);
            for (int j = i - 1; j >= 0; j--) {
                if (Objects.equals(rows.get(j).employerId(), row.employerId())) {
                    previous = rows.get(j);
                    break;
                }
            }
            if (previous == null) {
                result.add(new ChangeView(row, row.id() == START_ID, null, null, null, percent));
            } else {
                BigDecimal chf = row.grossMonthly().subtract(previous.grossMonthly());
                BigDecimal changePercent = Money.round(
                        Money.div(chf, previous.grossMonthly()).multiply(Money.HUNDRED), 2);
                result.add(new ChangeView(row, row.id() == START_ID, previous.grossMonthly(), chf, changePercent,
                        percent));
            }
        }
        return result;
    }
}
