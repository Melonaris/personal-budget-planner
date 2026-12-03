package ch.personalbudget.data;

import ch.personalbudget.data.Rows.EmployerRow;
import ch.personalbudget.data.Rows.MunicipalityRow;
import ch.personalbudget.data.Rows.TaxRowEntry;
import ch.personalbudget.data.Rows.UserRow;
import ch.personalbudget.data.Rows.YearSettingsRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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
        return jdbc.sql("insert into municipality (user_id, name, canton) values (:u,:n,:c) returning id")
                .param("u", userId).param("n", name).param("c", canton).query(Long.class).single();
    }

    // ---- tax tables ----

    public List<TaxRowEntry> taxRows(long userId, long municipalityId, int year, String profileHash) {
        return jdbc.sql("""
                select r.income, r.tax from tax_row r join tax_table t on t.id = r.tax_table_id
                where t.user_id=:u and t.municipality_id=:m and t.year=:y and t.profile_hash=:h
                order by r.income""")
                .param("u", userId).param("m", municipalityId).param("y", year).param("h", profileHash)
                .query(TaxRowEntry.class).list();
    }

    /** Replaces the table for (municipality, year, profile). Used by manual import and by the later automatic fetch. */
    @Transactional
    public void replaceTaxTable(long userId, long municipalityId, int year, String profileHash, String origin,
                                List<TaxRowEntry> rows) {
        long id = jdbc.sql("""
                insert into tax_table (user_id, municipality_id, year, profile_hash, status, origin, fetched_at)
                values (:u,:m,:y,:h,'OK',:o, now())
                on conflict (municipality_id, year, profile_hash)
                  do update set status='OK', origin=:o, fetched_at=now()
                returning id""")
                .param("u", userId).param("m", municipalityId).param("y", year).param("h", profileHash)
                .param("o", origin).query(Long.class).single();
        jdbc.sql("delete from tax_row where tax_table_id=:t").param("t", id).update();
        for (TaxRowEntry r : rows) {
            jdbc.sql("insert into tax_row (tax_table_id, income, tax) values (:t,:i,:x)")
                    .param("t", id).param("i", r.income()).param("x", r.tax()).update();
        }
    }
}
