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

/** V34: every group and position outside Sparen gets a variable of its own within its budget. */
@Testcontainers
class BudgetFormulasMigrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Test
    void duplicatesIncomeNamesAndNamesWithoutLettersAreRenamedOnce() {
        var db = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(db).target("33").load().migrate();
        var jdbc = JdbcClient.create(db);
        long a = scenario(jdbc, "Monatsbudget", true);
        long b = scenario(jdbc, "Kopie", false);

        long abos = group(jdbc, a, "Abos", 0, "NORMAL");
        long wohnen = group(jdbc, a, "Wohnen", 1, "NORMAL");
        long netto = group(jdbc, a, "Netto", 2, "NORMAL");
        long sparen = group(jdbc, a, "Sparen", 1000, "SAVINGS");
        item(jdbc, abos, "Abos", 0);            // same as its group
        item(jdbc, abos, "Handy Abo", 1);
        item(jdbc, wohnen, "handy_abo", 0);     // same variable, other spelling, other group
        item(jdbc, wohnen, "Handy-Abo", 1);     // and once more
        item(jdbc, wohnen, "2024", 2);          // no letter
        item(jdbc, wohnen, "Abos 2", 3);        // already has the name the first duplicate would get
        item(jdbc, sparen, "Abos", 0);          // Sparen has no variables: untouched
        item(jdbc, sparen, "Abos", 1);
        long other = group(jdbc, b, "Abos", 0, "NORMAL");   // another budget: untouched
        item(jdbc, other, "Handy Abo", 0);

        Flyway.configure().dataSource(db).load().migrate();

        assertThat(names(jdbc, "select name from budget_group where scenario_id = :s order by sort_order", a))
                .containsExactly("Abos", "Wohnen", "Netto 2", "Sparen");
        assertThat(names(jdbc, "select name from budget_item where group_id = :s order by sort_order", abos))
                .containsExactly("Abos 3", "Handy Abo");
        assertThat(names(jdbc, "select name from budget_item where group_id = :s order by sort_order", wohnen))
                .containsExactly("handy_abo 2", "Handy-Abo 3", "Position 2024", "Abos 2");
        assertThat(names(jdbc, "select name from budget_item where group_id = :s order by sort_order", sparen))
                .containsExactly("Abos", "Abos");
        assertThat(names(jdbc, "select name from budget_item where group_id = :s order by sort_order", other))
                .containsExactly("Handy Abo");
        assertThat(jdbc.sql("select count(*) from budget_item where formula is not null").query(Long.class).single())
                .isZero();
    }

    private static long scenario(JdbcClient jdbc, String name, boolean base) {
        return jdbc.sql("""
                insert into scenario (name, is_base, year, tax_civil_status, tax_denomination, tax_children)
                values (:n, :b, 2026, 'LEDIG', 'KONFESSIONSLOS', 0) returning id""")
                .param("n", name).param("b", base).query(Long.class).single();
    }

    private static long group(JdbcClient jdbc, long scenario, String name, int order, String kind) {
        return jdbc.sql("insert into budget_group (scenario_id, name, sort_order, kind) values (:s, :n, :o, :k) returning id")
                .param("s", scenario).param("n", name).param("o", order).param("k", kind).query(Long.class).single();
    }

    private static void item(JdbcClient jdbc, long group, String name, int order) {
        jdbc.sql("insert into budget_item (group_id, name, amount, sort_order) values (:g, :n, 10, :o)")
                .param("g", group).param("n", name).param("o", order).update();
    }

    private static List<String> names(JdbcClient jdbc, String sql, long id) {
        return jdbc.sql(sql).param("s", id).query(String.class).list();
    }
}
