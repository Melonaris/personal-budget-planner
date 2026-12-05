package ch.personalbudget.task;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** The yearly "check the deductions" task starts on the user's birthday. */
class DeductionCheckRuleTest {

    private static final DeductionCheckRule RULE = new DeductionCheckRule();
    private static final LocalDate LONG_AGO = LocalDate.of(2020, 1, 1);
    private static final LocalDate BIRTHDAY = LocalDate.of(1990, 3, 14);

    @Test
    void noBirthdayMeansNoTask() {
        assertThat(RULE.wanted(LocalDate.of(2026, 12, 4), LONG_AGO, null)).isEmpty();
    }

    @Test
    void theTaskStartsOnTheBirthday() {
        assertThat(RULE.wanted(LocalDate.of(2026, 3, 13), LONG_AGO, BIRTHDAY)).extracting(TaskRule.Wanted::year)
                .containsExactly(2025);
        var onDay = RULE.wanted(LocalDate.of(2026, 3, 14), LONG_AGO, BIRTHDAY);
        assertThat(onDay).extracting(TaskRule.Wanted::year).containsExactly(2025, 2026);
        assertThat(onDay.get(1).dueOn()).isEqualTo(LocalDate.of(2026, 3, 14));
        assertThat(onDay.get(1).kind()).isEqualTo(DeductionCheckRule.KIND);
    }

    @Test
    void lastYearsTaskIsStillCreatedAfterwards() {
        assertThat(RULE.wanted(LocalDate.of(2027, 1, 10), LONG_AGO, BIRTHDAY)).extracting(TaskRule.Wanted::year)
                .containsExactly(2026);
    }

    @Test
    void noTaskForABirthdayBeforeTheUserExisted() {
        // the user was created on 1 June 2026: the birthdays of 14 March 2025 and 2026 are in the past
        assertThat(RULE.wanted(LocalDate.of(2026, 12, 4), LocalDate.of(2026, 6, 1), BIRTHDAY)).isEmpty();
    }

    @Test
    void aLeapDayBirthdayIsTheLastDayOfFebruaryInOtherYears() {
        var wanted = RULE.wanted(LocalDate.of(2026, 3, 1), LONG_AGO, LocalDate.of(1992, 2, 29));
        assertThat(wanted).extracting(TaskRule.Wanted::dueOn)
                .containsExactly(LocalDate.of(2025, 2, 28), LocalDate.of(2026, 2, 28));
    }
}
