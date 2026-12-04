package ch.personalbudget.task;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * "Year-end check": on 31 December check the balances of the savings ledger (set them on the positions in Sparen).
 * They are the wealth of the next year's tax calculation. The task shows from 31 December on. If the app did not
 * run that day, last year's task is still created afterwards. No task for years before the user existed.
 */
@Component
public class YearEndCheckRule implements TaskRule {

    public static final String KIND = "YEAR_END_CHECK";

    @Override
    public List<Wanted> wanted(LocalDate today, LocalDate userSince, LocalDate birthday) {
        List<Wanted> result = new ArrayList<>();
        for (int year = today.getYear() - 1; year <= today.getYear(); year++) {
            LocalDate due = LocalDate.of(year, 12, 31);
            if (!today.isBefore(due) && year >= userSince.getYear()) {
                result.add(new Wanted(KIND, year, due));
            }
        }
        return result;
    }
}
