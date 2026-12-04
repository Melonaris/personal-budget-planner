package ch.personalbudget.data;

import ch.personalbudget.data.Rows.EmployerRow;
import ch.personalbudget.data.Rows.MunicipalityRow;
import ch.personalbudget.data.Rows.TaxRowEntry;
import ch.personalbudget.data.Rows.TaxTableRow;
import ch.personalbudget.data.Rows.UserRow;
import ch.personalbudget.data.Rows.YearSettingsRow;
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

/** Users, employers (with yearly salary settings), municipalities and tax tables. */
@Repository
public class PeopleRepo {

    private final JdbcClient jdbc;

    public PeopleRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ---- users ----

    public Optional<UserRow> findUser(String username) {
        return jdbc.sql("select id, username, password_hash from app_user where username=:u")
                .param("u", username).query(UserRow.class).optional();
    }

    public long countUsers() {
        return jdbc.sql("select count(*) from app_user").query(Long.class).single();
    }

    /** The day the user was created, in the given zone. */
    public LocalDate createdOn(long userId, java.time.ZoneId zone) {
        return jdbc.sql("select created_at from app_user where id=:u").param("u", userId)
                .query(OffsetDateTime.class).single().atZoneSameInstant(zone).toLocalDate();
    }

    public List<Long> userIds() {
        return jdbc.sql("select id from app_user order by id").query(Long.class).list();
    }

    public long insertUser(String username, String passwordHash) {
        return jdbc.sql("insert into app_user (username, password_hash) values (:u,:p) returning id")
                .param("u", username).param("p", passwordHash).query(Long.class).single();
    }

    // ---- employers ----

    public List<EmployerRow> employers(long userId) {
        return jdbc.sql("select * from employer where user_id=:u order by name").param("u", userId)
                .query(EmployerRow.class).list();
    }

    public Optional<EmployerRow> findEmployer(long userId, long id) {
        return jdbc.sql("select * from employer where id=:id and user_id=:u").param("id", id).param("u", userId)
                .query(EmployerRow.class).optional();
    }

    public long insertEmployer(long userId, String name) {
        return jdbc.sql("insert into employer (user_id, name) values (:u,:n) returning id")
                .param("u", userId).param("n", name).query(Long.class).single();
    }

    public boolean deleteEmployer(long userId, long id) {
        return jdbc.sql("delete from employer where id=:id and user_id=:u").param("id", id).param("u", userId)
                .update() > 0;
    }

    public List<YearSettingsRow> yearSettings(long employerId) {
        return jdbc.sql("select * from employer_year_settings where employer_id=:e order by year desc")
                .param("e", employerId).query(YearSettingsRow.class).list();
    }

    public Optional<YearSettingsRow> findYearSettings(long employerId, int year) {
        return jdbc.sql("select * from employer_year_settings where employer_id=:e and year=:y")
                .param("e", employerId).param("y", year).query(YearSettingsRow.class).optional();
    }

    /** Insert or update the settings of one employer for one year. */
    public void upsertYearSettings(long employerId, int year, BigDecimal baseGross, boolean has13th, int payments,
                                   BigDecimal ahv, BigDecimal alv, BigDecimal nbu, BigDecimal pk, String notes) {
        jdbc.sql("""
                insert into employer_year_settings (employer_id, year, base_gross_monthly, has_thirteenth_salary,
                  payments_per_year, ahv_rate, alv_rate, nbu_rate, pk_monthly, notes)
                values (:e,:y,:g,:h,:p,:ahv,:alv,:nbu,:pk,:n)
                on conflict (employer_id, year) do update set base_gross_monthly=:g, has_thirteenth_salary=:h,
                  payments_per_year=:p, ahv_rate=:ahv, alv_rate=:alv, nbu_rate=:nbu, pk_monthly=:pk, notes=:n""")
                .param("e", employerId).param("y", year).param("g", baseGross).param("h", has13th)
                .param("p", payments).param("ahv", ahv).param("alv", alv).param("nbu", nbu).param("pk", pk)
                .param("n", notes).update();
    }

    // ---- municipalities ----

    public List<MunicipalityRow> municipalities(long userId) {
        return jdbc.sql("select * from municipality where user_id=:u order by name").param("u", userId)
                .query(MunicipalityRow.class).list();
    }

    public Optional<MunicipalityRow> findMunicipality(long userId, long id) {
        return jdbc.sql("select * from municipality where id=:id and user_id=:u").param("id", id).param("u", userId)
                .query(MunicipalityRow.class).optional();
    }

    public long insertMunicipality(long userId, String name, String canton) {
        return insertMunicipality(userId, name, canton, null);
    }

    /** estvId = the ESTV location id (TaxLocationID) if it is already known, so the fetch needs no lookup. */
    public long insertMunicipality(long userId, String name, String canton, String estvId) {
        return jdbc.sql("insert into municipality (user_id, name, canton, estv_id) values (:u,:n,:c,:e) returning id")
                .param("u", userId).param("n", name).param("c", canton).param("e", estvId)
                .query(Long.class).single();
    }

    public boolean municipalityNameExists(long userId, String name) {
        return jdbc.sql("select count(*) from municipality where user_id=:u and lower(name)=lower(:n)")
                .param("u", userId).param("n", name).query(Long.class).single() > 0;
    }

    // ---- tax tables ----

    private static final String TABLE_COLUMNS = "id, user_id, municipality_id, year, profile_hash, household_hash, "
            + "status, origin, fetched_at, last_attempt_at, failures, last_error";

    /** Rows of the complete table (status OK) for exactly this profile; empty if there is none. */
    public List<TaxRowEntry> taxRows(long userId, long municipalityId, int year, String profileHash) {
        return jdbc.sql("""
                select r.income, r.tax from tax_row r join tax_table t on t.id = r.tax_table_id
                where t.user_id=:u and t.municipality_id=:m and t.year=:y and t.profile_hash=:h and t.status='OK'
                order by r.income""")
                .param("u", userId).param("m", municipalityId).param("y", year).param("h", profileHash)
                .query(TaxRowEntry.class).list();
    }

    public Optional<TaxTableRow> findTaxTable(long userId, long municipalityId, int year, String profileHash) {
        return jdbc.sql("select " + TABLE_COLUMNS + " from tax_table where user_id=:u and municipality_id=:m "
                        + "and year=:y and profile_hash=:h")
                .param("u", userId).param("m", municipalityId).param("y", year).param("h", profileHash)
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
    public Optional<TaxTableRow> estimateTable(long userId, long municipalityId, String householdHash) {
        return jdbc.sql("select " + TABLE_COLUMNS + " from tax_table where user_id=:u and municipality_id=:m "
                        + "and household_hash=:hh and status='OK' order by year desc, fetched_at desc limit 1")
                .param("u", userId).param("m", municipalityId).param("hh", householdHash)
                .query(TaxTableRow.class).optional();
    }

    /** All tables of a user that are not complete yet (for status display and the retry rule). */
    public List<TaxTableRow> incompleteTables(long userId) {
        return jdbc.sql("select " + TABLE_COLUMNS + " from tax_table where user_id=:u and status<>'OK'")
                .param("u", userId).query(TaxTableRow.class).list();
    }

    /** Creates the table in state FETCHING if it does not exist yet (an existing table is left alone). */
    public long ensureFetchingTable(long userId, long municipalityId, int year, String profileHash,
                                    String householdHash) {
        jdbc.sql("""
                insert into tax_table (user_id, municipality_id, year, profile_hash, household_hash, status, origin)
                values (:u,:m,:y,:h,:hh,'FETCHING','AUTO') on conflict (municipality_id, year, profile_hash) do nothing""")
                .param("u", userId).param("m", municipalityId).param("y", year).param("h", profileHash)
                .param("hh", householdHash).update();
        return findTaxTable(userId, municipalityId, year, profileHash).orElseThrow().id();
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

    // ---- birthday and wealth override ----

    public LocalDate birthday(long userId) {
        return jdbc.sql("select birthday from app_user where id=:u").param("u", userId)
                .query(LocalDate.class).optional().orElse(null);
    }

    public void setBirthday(long userId, LocalDate birthday) {
        jdbc.sql("update app_user set birthday=:b where id=:u").param("u", userId).param("b", birthday).update();
    }

    /** Whether budget items may be split between several people (the "Aufgeteilt auf" field). */
    public boolean splitItems(long userId) {
        return jdbc.sql("select split_items from app_user where id=:u").param("u", userId)
                .query(Boolean.class).single();
    }

    public void setSplitItems(long userId, boolean split) {
        jdbc.sql("update app_user set split_items=:s where id=:u").param("u", userId).param("s", split).update();
    }

    public Optional<BigDecimal> investmentOverride(long userId, int taxYear) {
        return jdbc.sql("select value from investment_override where user_id=:u and year=:y")
                .param("u", userId).param("y", taxYear).query(BigDecimal.class).optional();
    }

    public void setInvestmentOverride(long userId, int taxYear, BigDecimal value) {
        jdbc.sql("""
                insert into investment_override (user_id, year, value) values (:u,:y,:v)
                on conflict (user_id, year) do update set value=:v""")
                .param("u", userId).param("y", taxYear).param("v", value).update();
    }

    public boolean deleteInvestmentOverride(long userId, int taxYear) {
        return jdbc.sql("delete from investment_override where user_id=:u and year=:y")
                .param("u", userId).param("y", taxYear).update() > 0;
    }

    /** Replaces the table for (municipality, year, profile). Used by manual import. */
    @Transactional
    public void replaceTaxTable(long userId, long municipalityId, int year, String profileHash,
                                String householdHash, String origin, List<TaxRowEntry> rows) {
        long id = jdbc.sql("""
                insert into tax_table (user_id, municipality_id, year, profile_hash, household_hash, status, origin,
                  fetched_at, failures, last_error)
                values (:u,:m,:y,:h,:hh,'OK',:o, now(), 0, null)
                on conflict (municipality_id, year, profile_hash)
                  do update set status='OK', origin=:o, household_hash=:hh, fetched_at=now(), failures=0, last_error=null
                returning id""")
                .param("u", userId).param("m", municipalityId).param("y", year).param("h", profileHash)
                .param("hh", householdHash).param("o", origin).query(Long.class).single();
        jdbc.sql("delete from tax_row where tax_table_id=:t").param("t", id).update();
        for (TaxRowEntry r : rows) {
            jdbc.sql("insert into tax_row (tax_table_id, income, tax) values (:t,:i,:x)")
                    .param("t", id).param("i", r.income()).param("x", r.tax()).update();
        }
    }
}
