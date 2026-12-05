package ch.personalbudget.task;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.List;

/**
 * "Check the deductions": on the birthday, compare the deductions of the next payslip (AHV, ALV, NBU, pension fund)
 * with the values in the app, because some of them depend on the age. The task shows from the birthday on. If the
 * app did not run that day, last year's task is still created afterwards. No task without a birthday and none for
 * birthdays before the user existed. On 29 February the birthday is 28 February in other years.
 */
@Component
public class DeductionCheckRule implements TaskRule {

    public static final String KIND = "DEDUCTION_CHECK";

    @Override
    public List<Wanted> wanted(LocalDate today, LocalDate userSince, LocalDate birthday) {
        List<Wanted> result = new ArrayList<>();
        if (birthday == null) {
            return result;
        }
        MonthDay day = MonthDay.from(birthday);
        for (int year = today.getYear() - 1; year <= today.getYear(); year++) {
            LocalDate due = day.atYear(year);
            if (!today.isBefore(due) && !due.isBefore(userSince)) {
                result.add(new Wanted(KIND, year, due));
            }
        }
        return result;
    }
}
