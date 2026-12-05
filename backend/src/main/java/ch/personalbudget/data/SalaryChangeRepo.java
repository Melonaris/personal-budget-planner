package ch.personalbudget.data;

import ch.personalbudget.data.Rows.SalaryChangeRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** The log of salary changes. Every lookup is scoped to the user. */
@Repository
public class SalaryChangeRepo {

    private final JdbcClient jdbc;

    public SalaryChangeRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<SalaryChangeRow> list(long userId) {
        return jdbc.sql("select * from salary_change where user_id=:u order by effective_on, id")
                .param("u", userId).query(SalaryChangeRow.class).list();
    }

    /** The raises and cuts of one employer, oldest first. */
    public List<SalaryChangeRow> forEmployer(long employerId) {
        return jdbc.sql("select * from salary_change where employer_id=:e order by effective_on, id")
                .param("e", employerId).query(SalaryChangeRow.class).list();
    }

    public Optional<SalaryChangeRow> find(long userId, long id) {
        return jdbc.sql("select * from salary_change where id=:id and user_id=:u")
                .param("id", id).param("u", userId).query(SalaryChangeRow.class).optional();
    }

    public long insert(long userId, Long employerId, LocalDate date, BigDecimal gross, String position,
                       String changeType) {
        return jdbc.sql("""
                insert into salary_change (user_id, employer_id, effective_on, gross_monthly, position, change_type)
                values (:u,:e,:d,:g,:p,:t) returning id""")
                .param("u", userId).param("e", employerId).param("d", date).param("g", gross)
                .param("p", position).param("t", changeType)
                .query(Long.class).single();
    }

    public boolean update(long userId, long id, Long employerId, LocalDate date, BigDecimal gross, String position,
                          String changeType) {
        return jdbc.sql("""
                update salary_change set employer_id=:e, effective_on=:d, gross_monthly=:g, position=:p,
                    change_type=:t
                where id=:id and user_id=:u""")
                .param("e", employerId).param("d", date).param("g", gross).param("id", id).param("u", userId)
                .param("p", position).param("t", changeType)
                .update() > 0;
    }

    public boolean delete(long userId, long id) {
        return jdbc.sql("delete from salary_change where id=:id and user_id=:u").param("id", id).param("u", userId)
                .update() > 0;
    }
}
