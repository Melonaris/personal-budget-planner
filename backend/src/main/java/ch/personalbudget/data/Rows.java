package ch.personalbudget.data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Plain records that mirror the database tables. Column names map automatically (snake_case -> camelCase). */
public final class Rows {

    private Rows() {
    }

    /**
     * An employer with the entry and exit date, the start salary and the pay model. thirteenthMonths is empty when
     * the 13th salary is spread over all payments, else the months (1 to 12) in which a part of it is paid out.
     * hasMonthlyBonus off: no bonus version counts.
     */
    public record EmployerRow(long id, String name, boolean active, LocalDate startDate,
                              LocalDate endDate, BigDecimal baseGrossMonthly, boolean hasThirteenthSalary,
                              int paymentsPerYear, java.util.List<Integer> thirteenthMonths,
                              boolean hasMonthlyBonus, BigDecimal employmentPercent) {
    }

    /** The editable part of an employer. employmentPercent is the Pensum at the entry date (100 = full time). */
    public record EmployerData(String name, LocalDate startDate, LocalDate endDate, BigDecimal baseGrossMonthly,
                               boolean hasThirteenthSalary, int paymentsPerYear,
                               java.util.List<Integer> thirteenthMonths, boolean hasMonthlyBonus,
                               BigDecimal employmentPercent) {
    }

    /** Monthly bonus of an employer from validFrom until the next version. */
    public record BonusRow(long id, long employerId, LocalDate validFrom, BigDecimal amount) {
    }

    /** Deductions of an employer from validFrom until the next version. */
    public record DeductionRow(long id, long employerId, LocalDate validFrom, BigDecimal ahvRate,
                               BigDecimal alvRate, BigDecimal nbuRate, BigDecimal pkMonthly) {
    }

    public record MunicipalityRow(long id, String name, String estvId, String canton) {
    }

    public record ScenarioRow(long id, boolean isBase, String name, Long employerId, int year,
                              boolean yearFollowsCurrent, Long municipalityId, String taxCivilStatus, String taxDenomination, int taxChildren,
                              BigDecimal taxWealth, BigDecimal safetyMargin,
                              BigDecimal homeofficeDays, BigDecimal holidayWeeks,
                              BigDecimal pillar3aYearly, int emergencyMonths, BigDecimal emergencyBalance) {

        public ScenarioRow withYear(int newYear) {
            return new ScenarioRow(id, isBase, name, employerId, newYear, yearFollowsCurrent, municipalityId,
                    taxCivilStatus, taxDenomination, taxChildren, taxWealth, safetyMargin,
                    homeofficeDays, holidayWeeks, pillar3aYearly, emergencyMonths, emergencyBalance);
        }
    }

    /**
     * The editable part of a scenario. Also used as the request body. With yearFollowsCurrent the scenario always
     * uses the current year and the stored year is ignored.
     */
    public record ScenarioSettings(String name, Long employerId, int year, boolean yearFollowsCurrent,
                                   Long municipalityId,
                                   String taxCivilStatus, String taxDenomination, int taxChildren,
                                   BigDecimal taxWealth, BigDecimal safetyMargin,
                                   BigDecimal homeofficeDays, BigDecimal holidayWeeks,
                                   BigDecimal pillar3aYearly, int emergencyMonths, BigDecimal emergencyBalance) {

        public ScenarioSettings withName(String newName) {
            return new ScenarioSettings(newName, employerId, year, yearFollowsCurrent, municipalityId, taxCivilStatus, taxDenomination,
                    taxChildren, taxWealth, safetyMargin, homeofficeDays, holidayWeeks,
                    pillar3aYearly, emergencyMonths, emergencyBalance);
        }
    }

    /** hidden: only the Sparen group can be hidden, and only while it has no positions. */
    public record GroupRow(long id, long scenarioId, String name, boolean active, int sortOrder, String kind,
                           boolean hidden) {
    }

    /**
     * savingsSlot and free are only set in the Sparen group (PRIMARY / SECONDARY, free = Freiverfügbar).
     * formula: null when the amount is a plain number. Read from the database it is in its stored form (groups and
     * positions by id, see {@link ch.personalbudget.calc.Formula}); the API shows it with today's variables.
     */
    public record ItemRow(long id, long groupId, String name, BigDecimal amount, int timesPerYear, String kind,
                          int sharedBy, boolean active, boolean essential, String note, int sortOrder,
                          Long accountId, String savingsSlot, boolean free, String formula) {

        public ItemRow withFormula(String value) {
            return new ItemRow(id, groupId, name, amount, timesPerYear, kind, sharedBy, active, essential, note,
                    sortOrder, accountId, savingsSlot, free, value);
        }
    }

    /** kind = FIXED (up to amount (x timesPerYear / 12), served first) or PERCENT (share of the rest). Limits and start balance are optional. */
    public record TargetRow(long id, long scenarioId, String name, BigDecimal share, boolean emergencyFund,
                            int sortOrder, Long accountId, String kind, BigDecimal amount, int timesPerYear,
                            BigDecimal limitAmount, Integer limitMonths, BigDecimal startBalance,
                            boolean roundingSink, String note, boolean essential) {
    }

    /**
     * Target share of a group (groupId) or of one position (itemId): percent (whole number) of base, at least or at
     * most. base: NECESSARY, NET_AFTER_TAX, NET or GROSS. mode: AT_LEAST or AT_MOST. pill: ALWAYS (also when met)
     * or WARNINGS (only when missed). The Sparen group's target is the savings target.
     */
    public record ShareTargetRow(long id, Long groupId, Long itemId, int percent, String base, String mode,
                                 String pill) {
    }

    /** employmentPercent is only set on a Pensum change: the Pensum from effectiveOn on. Null = unchanged. */
    public record SalaryChangeRow(long id, Long employerId, LocalDate effectiveOn,
                                  BigDecimal grossMonthly, String position, String changeType,
                                  BigDecimal employmentPercent) {
    }

    public record LedgerEntryRow(long id, String fund, String kind, LocalDate entryDate,
                                  BigDecimal amount, String note, boolean caughtUp) {
    }

    public record AccountRow(long id, String name, String bank) {
    }

    /** A credit is independent of scenarios. interestFrom null = interest from the first draw; paidOffOn is set by hand. */
    public record CreditRow(long id, String name, BigDecimal yearlyRate, LocalDate interestFrom,
                            LocalDate repaymentStart, int runtimeMonths, boolean essential, Long accountId,
                            LocalDate paidOffOn) {
    }

    /** A credit that was added to a scenario. active null = it follows its dates, else switched on or off by hand. */
    public record ScenarioCreditRow(long scenarioId, long creditId, Boolean active) {
    }

    public record DrawRow(long id, long creditId, LocalDate drawDate, BigDecimal amount) {
    }

    /** status OK = complete, FETCHING = rows are still being fetched (not used for the calculation). */
    public record TaxTableRow(long id, long municipalityId, int year, String profileHash,
                              String householdHash, String status, String origin, java.time.Instant fetchedAt,
                              java.time.Instant lastAttemptAt, int failures, String lastError) {
    }

    public record TaxRowEntry(BigDecimal income, BigDecimal tax) {
    }

    /** Wealth tax table of a municipality, year and household; status like {@link TaxTableRow}. */
    public record WealthTableRow(long id, long municipalityId, int year, String householdHash, String status,
                                 java.time.Instant fetchedAt, java.time.Instant lastAttemptAt, int failures,
                                 String lastError) {
    }

    /** One step of a wealth table: the yearly wealth tax at that wealth. */
    public record WealthRowEntry(BigDecimal wealth, BigDecimal tax) {
    }
}
