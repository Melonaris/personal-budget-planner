package ch.personalbudget.data;

import ch.personalbudget.data.Rows.CreditRow;
import ch.personalbudget.data.Rows.DrawRow;
import ch.personalbudget.data.Rows.ScenarioCreditRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** The credits of a user with their draws, and which scenarios they were added to. */
@Repository
public class CreditRepo {

    private final JdbcClient jdbc;

    public CreditRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<CreditRow> list(long userId) {
        return jdbc.sql("select * from credit where user_id=:u order by name, id")
                .param("u", userId).query(CreditRow.class).list();
    }

    public Optional<CreditRow> find(long userId, long id) {
        return jdbc.sql("select * from credit where id=:id and user_id=:u").param("id", id).param("u", userId)
                .query(CreditRow.class).optional();
    }

    public boolean nameExists(long userId, String name, long exceptId) {
        return jdbc.sql("select count(*) from credit where user_id=:u and name=:n and id <> :id")
                .param("u", userId).param("n", name).param("id", exceptId).query(Long.class).single() > 0;
    }

    @Transactional
    public long insert(long userId, CreditRow c, List<DrawRow> draws) {
        long id = jdbc.sql("""
                insert into credit (user_id, name, yearly_rate, interest_from, repayment_start, runtime_months,
                  essential, account_id)
                values (:u,:n,:r,:i,:d,:m,:e,:acct) returning id""")
                .param("u", userId).param("n", c.name()).param("r", c.yearlyRate()).param("i", c.interestFrom())
                .param("d", c.repaymentStart()).param("m", c.runtimeMonths()).param("e", c.essential())
                .param("acct", c.accountId()).query(Long.class).single();
        replaceDraws(id, draws);
        return id;
    }

    @Transactional
    public void update(long id, CreditRow c, List<DrawRow> draws) {
        jdbc.sql("""
                update credit set name=:n, yearly_rate=:r, interest_from=:i, repayment_start=:d, runtime_months=:m,
                  essential=:e, account_id=:acct where id=:id""")
                .param("n", c.name()).param("r", c.yearlyRate()).param("i", c.interestFrom())
                .param("d", c.repaymentStart()).param("m", c.runtimeMonths()).param("e", c.essential())
                .param("acct", c.accountId()).param("id", id).update();
        replaceDraws(id, draws);
    }

    /** null: not paid off after all. The scenarios keep their link, so the credit comes back where it was. */
    public void setPaidOff(long id, LocalDate on) {
        jdbc.sql("update credit set paid_off_on=:d where id=:id").param("d", on).param("id", id).update();
    }

    public void delete(long id) {
        jdbc.sql("delete from credit where id=:id").param("id", id).update();
    }

    public List<DrawRow> draws(long creditId) {
        return jdbc.sql("select * from credit_draw where credit_id=:c order by draw_date, id")
                .param("c", creditId).query(DrawRow.class).list();
    }

    private void replaceDraws(long creditId, List<DrawRow> draws) {
        jdbc.sql("delete from credit_draw where credit_id=:c").param("c", creditId).update();
        for (DrawRow d : draws) {
            jdbc.sql("insert into credit_draw (credit_id, draw_date, amount) values (:c,:d,:a)")
                    .param("c", creditId).param("d", d.drawDate()).param("a", d.amount()).update();
        }
    }

    // ---- credits in a scenario ----

    public List<ScenarioCreditRow> ofScenario(long scenarioId) {
        return jdbc.sql("select * from scenario_credit where scenario_id=:s").param("s", scenarioId)
                .query(ScenarioCreditRow.class).list();
    }

    /** Adding a credit that is already there changes nothing. */
    public void addToScenario(long scenarioId, long creditId) {
        jdbc.sql("insert into scenario_credit (scenario_id, credit_id) values (:s,:c) on conflict do nothing")
                .param("s", scenarioId).param("c", creditId).update();
    }

    public boolean switchInScenario(long scenarioId, long creditId, boolean active) {
        return jdbc.sql("update scenario_credit set active=:a where scenario_id=:s and credit_id=:c")
                .param("a", active).param("s", scenarioId).param("c", creditId).update() > 0;
    }

    public boolean removeFromScenario(long scenarioId, long creditId) {
        return jdbc.sql("delete from scenario_credit where scenario_id=:s and credit_id=:c")
                .param("s", scenarioId).param("c", creditId).update() > 0;
    }
}
