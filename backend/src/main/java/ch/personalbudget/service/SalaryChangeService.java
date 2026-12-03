package ch.personalbudget.service;

import ch.personalbudget.calc.Money;
import ch.personalbudget.data.Rows.SalaryChangeRow;
import ch.personalbudget.data.SalaryChangeRepo;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The salary-change log with the change against the previous entry of the same employer. Read-only information. */
@Service
public class SalaryChangeService {

    /** The change fields are null for the first entry of an employer. */
    public record ChangeView(SalaryChangeRow change, BigDecimal previousGross, BigDecimal changeChf,
                             BigDecimal changePercent) {
    }

    private final SalaryChangeRepo repo;

    public SalaryChangeService(SalaryChangeRepo repo) {
        this.repo = repo;
    }

    public List<ChangeView> views(long userId) {
        return withChanges(repo.list(userId));
    }

    /** rows must be sorted by date. Entries without employer form one group of their own. */
    public static List<ChangeView> withChanges(List<SalaryChangeRow> rows) {
        List<ChangeView> result = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            SalaryChangeRow row = rows.get(i);
            SalaryChangeRow previous = null;
            for (int j = i - 1; j >= 0; j--) {
                if (Objects.equals(rows.get(j).employerId(), row.employerId())) {
                    previous = rows.get(j);
                    break;
                }
            }
            if (previous == null) {
                result.add(new ChangeView(row, null, null, null));
            } else {
                BigDecimal chf = row.grossMonthly().subtract(previous.grossMonthly());
                BigDecimal percent = Money.round(
                        Money.div(chf, previous.grossMonthly()).multiply(Money.HUNDRED), 2);
                result.add(new ChangeView(row, previous.grossMonthly(), chf, percent));
            }
        }
        return result;
    }
}
