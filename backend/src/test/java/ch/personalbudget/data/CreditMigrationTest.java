package ch.personalbudget.data;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** V23 moves the credits from the scenarios to the user: equal copies become one, nothing else is lost. */
@Testcontainers
class CreditMigrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    private JdbcClient jdbc;

    private long scenario(long user, String name, boolean base) {
        return jdbc.sql("insert into scenario (user_id, name, is_base, year) values (:u,:n,:b,2026) returning id")
                .param("u", user).param("n", name).param("b", base).query(Long.class).single();
    }

    private void credit(long scenario, String name, String rate, String start, boolean active, boolean auto) {
        long id = jdbc.sql("""
                insert into credit (scenario_id, name, yearly_rate, repayment_start, runtime_months, active, auto_activate)
                values (:s,:n,:r::numeric,:d::date,1200,:a,:aa) returning id""").param("s", scenario).param("n", name)
                .param("r", rate).param("d", start).param("a", active).param("aa", auto).query(Long.class).single();
        jdbc.sql("insert into credit_draw (credit_id, draw_date, amount) values (:c,'2019-01-01',1000),(:c,'2019-02-01',500)")
                .param("c", id).update();
    }

    @Test
    void equalCopiesAreMergedAndDifferentOnesKeptUnderTheirOwnName() {
        var db = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(db).target("22").load().migrate();
        jdbc = JdbcClient.create(db);
        List<Long> users = jdbc.sql("insert into app_user (username, password_hash) values ('a','x'),('b','x') returning id")
                .query(Long.class).list();
        long other = scenario(users.get(0), "Mit Auto", false); // older than the base scenario
        long base = scenario(users.get(0), "Monatsbudget", true);
        long foreign = scenario(users.get(1), "Monatsbudget", true);

        credit(other, "Studium", "0.01", "2060-01-01", true, true);
        credit(base, "Studium", "0.01", "2060-01-01", false, true);     // the same, only the switch differs
        credit(foreign, "Studium", "0.01", "2060-01-01", false, true);  // another user
        credit(base, "Auto", "0.02", "2020-01-01", false, false);       // off in the base although it has started
        credit(other, "Auto", "0.03", "2020-01-01", false, false);      // same name, other rate
        credit(other, "Boot", "0.03", "2020-01-01", false, true);

        Flyway.configure().dataSource(db).target("27").load().migrate(); // V28 removes the users

        assertThat(names(users.get(0))).containsExactly("Auto", "Auto (Mit Auto)", "Boot", "Studium");
        assertThat(names(users.get(1))).containsExactly("Studium");
        assertThat(links(other)).containsExactly("Auto (Mit Auto):false", "Boot:null", "Studium:true");
        assertThat(links(base)).containsExactly("Studium:null");
        assertThat(links(foreign)).containsExactly("Studium:null");
        assertThat(jdbc.sql("select count(*) from credit_draw").query(Long.class).single()).isEqualTo(10); // 5 x 2
    }

    private List<String> names(long user) {
        return jdbc.sql("select name from credit where user_id=:u order by name").param("u", user)
                .query(String.class).list();
    }

    private List<String> links(long scenario) {
        return jdbc.sql("""
                select c.name || ':' || coalesce(l.active::text, 'null')
                from scenario_credit l join credit c on c.id = l.credit_id where l.scenario_id=:s order by c.name""")
                .param("s", scenario).query(String.class).list();
    }
}
