package ch.personalbudget.data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Plain records that mirror the database tables. Column names map automatically (snake_case -> camelCase). */
public final class Rows {

    private Rows() {
    }

    public record UserRow(long id, String username, String passwordHash) {
    }

    public record EmployerRow(long id, long userId, String name, boolean active) {
    }

    public record YearSettingsRow(long id, long employerId, int year, BigDecimal baseGrossMonthly,
                                  boolean hasThirteenthSalary, int paymentsPerYear,
                                  BigDecimal ahvRate, BigDecimal alvRate, BigDecimal nbuRate,
                                  BigDecimal pkMonthly, String notes) {
    }

    public record MunicipalityRow(long id, long userId, String name, String estvId, String canton) {
    }

    public record ScenarioRow(long id, long userId, boolean isBase, String name, Long employerId, int year,
                              Long municipalityId, String taxCivilStatus, String taxDenomination, int taxChildren,
                              BigDecimal taxPartnerIncome, BigDecimal taxWealth, BigDecimal safetyMargin,
                              BigDecimal homeofficeDays, BigDecimal holidayWeeks, BigDecimal savingsThreshold,
                              BigDecimal pillar3aYearly, int emergencyMonths, BigDecimal emergencyBalance) {
    }

    /** The editable part of a scenario. Also used as the request body. */
    public record ScenarioSettings(String name, Long employerId, int year, Long municipalityId,
                                   String taxCivilStatus, String taxDenomination, int taxChildren,
                                   BigDecimal taxPartnerIncome, BigDecimal taxWealth, BigDecimal safetyMargin,
                                   BigDecimal homeofficeDays, BigDecimal holidayWeeks, BigDecimal savingsThreshold,
                                   BigDecimal pillar3aYearly, int emergencyMonths, BigDecimal emergencyBalance) {
    }

    /** hidden: only the Sparen group can be hidden, and only while it has no positions. */
    public record GroupRow(long id, long scenarioId, String name, boolean active, int sortOrder, String kind,
                           boolean hidden) {
    }

    /** savingsSlot and free are only set in the Sparen group (PRIMARY / SECONDARY, free = Freiverfügbar). */
    public record ItemRow(long id, long groupId, String name, BigDecimal amount, int timesPerYear, String kind,
                          int sharedBy, boolean active, boolean essential, String note, int sortOrder,
                          Long accountId, String savingsSlot, boolean free) {
    }

    /** kind = FIXED (up to amount (x timesPerYear / 12), served first) or PERCENT (share of the rest). Limits and start balance are optional. */
    public record TargetRow(long id, long scenarioId, String name, BigDecimal share, boolean emergencyFund,
                            int sortOrder, Long accountId, String kind, BigDecimal amount, int timesPerYear,
                            BigDecimal limitAmount, Integer limitMonths, BigDecimal startBalance) {
    }

    public record SalaryChangeRow(long id, long userId, Long employerId, LocalDate effectiveOn,
                                  BigDecimal grossMonthly) {
    }

    public record LedgerEntryRow(long id, long userId, String fund, String kind, LocalDate entryDate,
                                  BigDecimal amount, String note, boolean caughtUp) {
    }

    public record AccountRow(long id, long userId, String name, String bank, String kind) {
    }

    public record CreditRow(long id, long scenarioId, String name, BigDecimal yearlyRate, LocalDate repaymentStart,
                            int runtimeMonths, boolean active, boolean autoActivate, boolean essential,
                            Long accountId) {
    }

    public record DrawRow(long id, long creditId, LocalDate drawDate, BigDecimal amount) {
    }

    /** status OK = complete, FETCHING = rows are still being fetched (not used for the calculation). */
    public record TaxTableRow(long id, long userId, long municipalityId, int year, String profileHash,
                              String householdHash, String status, String origin, java.time.Instant fetchedAt,
                              java.time.Instant lastAttemptAt, int failures, String lastError) {
    }

    public record TaxRowEntry(BigDecimal income, BigDecimal tax) {
    }
}
