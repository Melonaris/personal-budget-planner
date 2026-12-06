package ch.personalbudget.data;

import ch.personalbudget.data.Rows.BonusRow;
import ch.personalbudget.data.Rows.DeductionRow;
import ch.personalbudget.data.Rows.EmployerData;
import ch.personalbudget.data.Rows.EmployerRow;
import ch.personalbudget.data.Rows.MunicipalityRow;
import ch.personalbudget.data.Rows.TaxRowEntry;
import ch.personalbudget.data.Rows.TaxTableRow;
import ch.personalbudget.data.Rows.WealthRowEntry;
import ch.personalbudget.data.Rows.WealthTableRow;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/** Employers (with dated deductions and bonuses), municipalities and tax tables. */
@Repository
public class PeopleRepo {

    private final JdbcClient jdbc;

    public PeopleRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ---- employers ----

    private static final String EMPLOYER_COLUMNS = "id, name, active, start_date, end_date, "
            + "base_gross_monthly, has_thirteenth_salary, payments_per_year, thirteenth_months, "
            + "has_monthly_bonus, employment_percent";

    private static final RowMapper<EmployerRow> EMPLOYER_MAPPER = (rs, n) -> new EmployerRow(
            rs.getLong("id"), rs.getString("name"), rs.getBoolean("active"),
            rs.getObject("start_date", LocalDate.class), rs.getObject("end_date", LocalDate.class),
            rs.getBigDecimal("base_gross_monthly"), rs.getBoolean("has_thirteenth_salary"),
            rs.getInt("payments_per_year"), parseMonths(rs.getString("thirteenth_months")),
            rs.getBoolean("has_monthly_bonus"), rs.getBigDecimal("employment_percent"));

    private static List<Integer> parseMonths(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(csv.split(",")).map(String::trim).map(Integer::valueOf).toList();
    }

    private static String monthsCsv(List<Integer> months) {
        return months == null || months.isEmpty() ? null
                : months.stream().sorted().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
    }

    public List<EmployerRow> employers() {
        return jdbc.sql("select " + EMPLOYER_COLUMNS + " from employer order by name").query(EMPLOYER_MAPPER).list();
    }

    public Optional<EmployerRow> findEmployer(long id) {
        return jdbc.sql("select " + EMPLOYER_COLUMNS + " from employer where id=:id")
                .param("id", id).query(EMPLOYER_MAPPER).optional();
    }

    public long insertEmployer(EmployerData d) {
        return jdbc.sql("""
                insert into employer (name, start_date, end_date, base_gross_monthly, has_thirteenth_salary,
                  payments_per_year, thirteenth_months, has_monthly_bonus, employment_percent)
                values (:n,:s,:e,:g,:h,:p,:m,:b,:pc) returning id""").param("n", d.name()).param("s", d.startDate())
                        .param("e", d.endDate())
                .param("g", d.baseGrossMonthly()).param("h", d.hasThirteenthSalary())
                .param("p", d.paymentsPerYear()).param("m", monthsCsv(d.thirteenthMonths()))
                .param("b", d.hasMonthlyBonus()).param("pc", d.employmentPercent())
                .query(Long.class).single();
    }

    public boolean updateEmployer(long id, EmployerData d) {
        return jdbc.sql("""
                update employer set name=:n, start_date=:s, end_date=:e, base_gross_monthly=:g,
                  has_thirteenth_salary=:h, payments_per_year=:p, thirteenth_months=:m, has_monthly_bonus=:b,
                  employment_percent=:pc
                where id=:id""")
                .param("n", d.name()).param("s", d.startDate()).param("e", d.endDate())
                .param("g", d.baseGrossMonthly()).param("h", d.hasThirteenthSalary())
                .param("p", d.paymentsPerYear()).param("m", monthsCsv(d.thirteenthMonths()))
                .param("b", d.hasMonthlyBonus()).param("pc", d.employmentPercent()).param("id", id).update() > 0;
    }

    public boolean deleteEmployer(long id) {
        return jdbc.sql("delete from employer where id=:id").param("id", id)
                .update() > 0;
    }

    // ---- deductions (dated versions) ----

    /** Newest version first. */
    public List<DeductionRow> deductions(long employerId) {
        return jdbc.sql("select * from employer_deduction where employer_id=:e order by valid_from desc")
                .param("e", employerId).query(DeductionRow.class).list();
    }

    public Optional<DeductionRow> findDeduction(long employerId, long id) {
        return jdbc.sql("select * from employer_deduction where id=:id and employer_id=:e")
                .param("id", id).param("e", employerId).query(DeductionRow.class).optional();
    }

    /** Insert or update the version that starts on validFrom. */
    public void upsertDeduction(long employerId, LocalDate validFrom, BigDecimal ahv, BigDecimal alv,
                                BigDecimal nbu, BigDecimal pk) {
        jdbc.sql("""
                insert into employer_deduction (employer_id, valid_from, ahv_rate, alv_rate, nbu_rate, pk_monthly)
                values (:e,:d,:ahv,:alv,:nbu,:pk)
                on conflict (employer_id, valid_from) do update set ahv_rate=:ahv, alv_rate=:alv, nbu_rate=:nbu,
                  pk_monthly=:pk""")
                .param("e", employerId).param("d", validFrom).param("ahv", ahv).param("alv", alv)
                .param("nbu", nbu).param("pk", pk).update();
    }

    public boolean deleteDeduction(long employerId, long id) {
        return jdbc.sql("delete from employer_deduction where id=:id and employer_id=:e")
                .param("id", id).param("e", employerId).update() > 0;
    }

    // ---- monthly bonus (dated versions) ----

    /** Newest version first. */
    public List<BonusRow> bonuses(long employerId) {
        return jdbc.sql("select * from employer_bonus where employer_id=:e order by valid_from desc")
                .param("e", employerId).query(BonusRow.class).list();
    }

    /** Insert or update the version that starts on validFrom. */
    public void upsertBonus(long employerId, LocalDate validFrom, BigDecimal amount) {
        jdbc.sql("""
                insert into employer_bonus (employer_id, valid_from, amount) values (:e,:d,:a)
                on conflict (employer_id, valid_from) do update set amount=:a""")
                .param("e", employerId).param("d", validFrom).param("a", amount).update();
    }

    // ---- municipalities ----

    public List<MunicipalityRow> municipalities() {
        return jdbc.sql("select * from municipality order by name")
                .query(MunicipalityRow.class).list();
    }

    public Optional<MunicipalityRow> findMunicipality(long id) {
        return jdbc.sql("select * from municipality where id=:id").param("id", id)
                .query(MunicipalityRow.class).optional();
    }

    public long insertMunicipality(String name, String canton) {
        return insertMunicipality(name, canton, null);
    }

    /** estvId = the ESTV location id (TaxLocationID) if it is already known, so the fetch needs no lookup. */
    public long insertMunicipality(String name, String canton, String estvId) {
        return jdbc.sql("insert into municipality (name, canton, estv_id) values (:n,:c,:e) returning id")
                .param("n", name).param("c", canton).param("e", estvId)
                .query(Long.class).single();
    }

    public boolean municipalityNameExists(String name) {
        return jdbc.sql("select count(*) from municipality where lower(name)=lower(:n)").param("n", name)
                .query(Long.class).single() > 0;
    }

    // ---- tax tables ----

    private static final String TABLE_COLUMNS = "id, municipality_id, year, profile_hash, household_hash, "
            + "status, origin, fetched_at, last_attempt_at, failures, last_error";

    /** Rows of the complete table (status OK) for exactly this profile; empty if there is none. */
    public List<TaxRowEntry> taxRows(long municipalityId, int year, String profileHash) {
        return jdbc.sql("""
                select r.income, r.tax from tax_row r join tax_table t on t.id = r.tax_table_id
                where t.municipality_id=:m and t.year=:y and t.profile_hash=:h and t.status='OK'
                order by r.income""").param("m", municipalityId).param("y", year).param("h", profileHash)
                .query(TaxRowEntry.class).list();
    }

    public Optional<TaxTableRow> findTaxTable(long municipalityId, int year, String profileHash) {
        return jdbc.sql("select " + TABLE_COLUMNS + " from tax_table where municipality_id=:m "
                        + "and year=:y and profile_hash=:h").param("m", municipalityId).param("y", year)
                                .param("h", profileHash)
                .query(TaxTableRow.class).optional();
    }

    public List<TaxRowEntry> taxRowsOf(long tableId) {
        return jdbc.sql("select income, tax from tax_row where tax_table_id=:t order by income")
                .param("t", tableId).query(TaxRowEntry.class).list();
    }

    /**
     * Latest complete table of the same municipality and household from any other year or profile,
     * used as an estimate while the exact table is missing.
     */
    public Optional<TaxTableRow> estimateTable(long municipalityId, String householdHash) {
        return jdbc.sql("select " + TABLE_COLUMNS + " from tax_table where municipality_id=:m "
                        + "and household_hash=:hh and status='OK' order by year desc, fetched_at desc limit 1")
                                .param("m", municipalityId).param("hh", householdHash)
                .query(TaxTableRow.class).optional();
    }

    /** All tables that are not complete yet (for status display and the retry rule). */
    public List<TaxTableRow> incompleteTables() {
        return jdbc.sql("select " + TABLE_COLUMNS + " from tax_table where status<>'OK'")
                .query(TaxTableRow.class).list();
    }

    /** Creates the table in state FETCHING if it does not exist yet (an existing table is left alone). */
    public long ensureFetchingTable(long municipalityId, int year, String profileHash,
                                    String householdHash) {
        jdbc.sql("""
                insert into tax_table (municipality_id, year, profile_hash, household_hash, status, origin)
                values (:m,:y,:h,:hh,'FETCHING','AUTO') on conflict (municipality_id, year, profile_hash) do nothing""").param("m", municipalityId).param("y", year).param("h", profileHash)
                .param("hh", householdHash).update();
        return findTaxTable(municipalityId, year, profileHash).orElseThrow().id();
    }

    public void addTaxRow(long tableId, BigDecimal income, BigDecimal tax) {
        jdbc.sql("""
                insert into tax_row (tax_table_id, income, tax) values (:t,:i,:x)
                on conflict (tax_table_id, income) do update set tax=:x""")
                .param("t", tableId).param("i", income).param("x", tax).update();
    }

    /** The time comes from the application clock (not the database's), so the retry rule can be tested. */
    public void markTableComplete(long tableId, Instant at) {
        jdbc.sql("update tax_table set status='OK', fetched_at=:at, last_attempt_at=:at, failures=0, "
                + "last_error=null where id=:t").param("t", tableId).param("at", utc(at)).update();
    }

    public void recordAttempt(long tableId, int failures, String error, Instant at) {
        jdbc.sql("update tax_table set last_attempt_at=:at, failures=:f, last_error=:e where id=:t")
                .param("t", tableId).param("f", failures).param("e", error).param("at", utc(at)).update();
    }

    private static OffsetDateTime utc(Instant at) {
        return OffsetDateTime.ofInstant(at, ZoneOffset.UTC);
    }

    public void setMunicipalityEstvId(long municipalityId, String estvId) {
        jdbc.sql("update municipality set estv_id=:e where id=:id").param("id", municipalityId).param("e", estvId)
                .update();
    }

    /** Replaces the table for (municipality, year, profile). Used to seed the demo. */
    @Transactional
    public void replaceTaxTable(long municipalityId, int year, String profileHash,
                                String householdHash, String origin, List<TaxRowEntry> rows) {
        long id = jdbc.sql("""
                insert into tax_table (municipality_id, year, profile_hash, household_hash, status, origin,
                  fetched_at, failures, last_error)
                values (:m,:y,:h,:hh,'OK',:o, now(), 0, null)
                on conflict (municipality_id, year, profile_hash)
                  do update set status='OK', origin=:o, household_hash=:hh, fetched_at=now(), failures=0, last_error=null
                returning id""").param("m", municipalityId).param("y", year).param("h", profileHash)
                .param("hh", householdHash).param("o", origin).query(Long.class).single();
        jdbc.sql("delete from tax_row where tax_table_id=:t").param("t", id).update();
        for (TaxRowEntry r : rows) {
            jdbc.sql("insert into tax_row (tax_table_id, income, tax) values (:t,:i,:x)")
                    .param("t", id).param("i", r.income()).param("x", r.tax()).update();
        }
    }

    // ---- wealth tables ----

    private static final String WEALTH_COLUMNS = "id, municipality_id, year, household_hash, status, fetched_at, "
            + "last_attempt_at, failures, last_error";

    public Optional<WealthTableRow> findWealthTable(long municipalityId, int year, String householdHash) {
        return jdbc.sql("select " + WEALTH_COLUMNS + " from wealth_table where municipality_id=:m and year=:y "
                        + "and household_hash=:h").param("m", municipalityId).param("y", year)
                .param("h", householdHash).query(WealthTableRow.class).optional();
    }

    public List<WealthRowEntry> wealthRowsOf(long tableId) {
        return jdbc.sql("select wealth, tax from wealth_row where wealth_table_id=:t order by wealth")
                .param("t", tableId).query(WealthRowEntry.class).list();
    }

    /** Rows of the complete wealth table (status OK); empty if there is none. */
    public List<WealthRowEntry> wealthRows(long municipalityId, int year, String householdHash) {
        return findWealthTable(municipalityId, year, householdHash).filter(t -> "OK".equals(t.status()))
                .map(t -> wealthRowsOf(t.id())).orElse(List.of());
    }

    /** Creates the wealth table in state FETCHING if it does not exist yet (an existing one is left alone). */
    public long ensureWealthTable(long municipalityId, int year, String householdHash) {
        jdbc.sql("""
                insert into wealth_table (municipality_id, year, household_hash) values (:m,:y,:h)
                on conflict (municipality_id, year, household_hash) do nothing""")
                .param("m", municipalityId).param("y", year).param("h", householdHash).update();
        return findWealthTable(municipalityId, year, householdHash).orElseThrow().id();
    }

    public void addWealthRow(long tableId, BigDecimal wealth, BigDecimal tax) {
        jdbc.sql("""
                insert into wealth_row (wealth_table_id, wealth, tax) values (:t,:w,:x)
                on conflict (wealth_table_id, wealth) do update set tax=:x""")
                .param("t", tableId).param("w", wealth).param("x", tax).update();
    }

    public void markWealthTableComplete(long tableId, Instant at) {
        jdbc.sql("update wealth_table set status='OK', fetched_at=:at, last_attempt_at=:at, failures=0, "
                + "last_error=null where id=:t").param("t", tableId).param("at", utc(at)).update();
    }

    public void recordWealthAttempt(long tableId, int failures, String error, Instant at) {
        jdbc.sql("update wealth_table set last_attempt_at=:at, failures=:f, last_error=:e where id=:t")
                .param("t", tableId).param("f", failures).param("e", error).param("at", utc(at)).update();
    }

    /** Replaces a wealth table with a complete one. Used to seed the demo. */
    @Transactional
    public void replaceWealthTable(long municipalityId, int year, String householdHash, List<WealthRowEntry> rows) {
        long id = ensureWealthTable(municipalityId, year, householdHash);
        jdbc.sql("delete from wealth_row where wealth_table_id=:t").param("t", id).update();
        for (WealthRowEntry r : rows) {
            addWealthRow(id, r.wealth(), r.tax());
        }
        markWealthTableComplete(id, Instant.now());
    }

    /** Wealth tables that are not complete yet (for the status display and the retry rule). */
    public List<WealthTableRow> incompleteWealthTables() {
        return jdbc.sql("select " + WEALTH_COLUMNS + " from wealth_table where status<>'OK'")
                .query(WealthTableRow.class).list();
    }

    // ---- requests to the ESTV (for the limit per hour) ----

    public void recordEstvRequest(Instant at) {
        jdbc.sql("insert into estv_request (at) values (:at)").param("at", utc(at)).update();
    }

    /** The times of the requests since the given instant, oldest first. */
    public List<Instant> estvRequestsSince(Instant since) {
        return jdbc.sql("select at from estv_request where at > :s order by at").param("s", utc(since))
                .query(OffsetDateTime.class).list().stream().map(OffsetDateTime::toInstant).toList();
    }

    /** Old entries are of no use: the limit looks at one hour. */
    public void deleteEstvRequestsBefore(Instant before) {
        jdbc.sql("delete from estv_request where at <= :b").param("b", utc(before)).update();
    }
}
