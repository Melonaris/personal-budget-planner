package ch.personalbudget.data;

import ch.personalbudget.data.Rows.SalaryChangeRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** The log of salary changes. */
@Repository
public class SalaryChangeRepo {

    private final JdbcClient jdbc;

    public SalaryChangeRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<SalaryChangeRow> list() {
        return jdbc.sql("select * from salary_change order by effective_on, id").query(SalaryChangeRow.class).list();
    }

    /** The raises and cuts of one employer, oldest first. */
    public List<SalaryChangeRow> forEmployer(long employerId) {
        return jdbc.sql("select * from salary_change where employer_id=:e order by effective_on, id")
                .param("e", employerId).query(SalaryChangeRow.class).list();
    }

    public Optional<SalaryChangeRow> find(long id) {
        return jdbc.sql("select * from salary_change where id=:id")
                .param("id", id).query(SalaryChangeRow.class).optional();
    }

    public long insert(Long employerId, LocalDate date, BigDecimal gross, String position,
                       String changeType, BigDecimal employmentPercent) {
        return jdbc.sql("""
                insert into salary_change (employer_id, effective_on, gross_monthly, position, change_type,
                    employment_percent)
                values (:e,:d,:g,:p,:t,:pc) returning id""").param("e", employerId).param("d", date).param("g", gross)
                .param("p", position).param("t", changeType).param("pc", employmentPercent)
                .query(Long.class).single();
    }

    public boolean update(long id, Long employerId, LocalDate date, BigDecimal gross, String position,
                          String changeType, BigDecimal employmentPercent) {
        return jdbc.sql("""
                update salary_change set employer_id=:e, effective_on=:d, gross_monthly=:g, position=:p,
                    change_type=:t, employment_percent=:pc
                where id=:id""")
                .param("e", employerId).param("d", date).param("g", gross).param("id", id)
                .param("p", position).param("t", changeType).param("pc", employmentPercent)
                .update() > 0;
    }

    public boolean delete(long id) {
        return jdbc.sql("delete from salary_change where id=:id").param("id", id)
                .update() > 0;
    }
}
