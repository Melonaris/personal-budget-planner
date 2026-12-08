package ch.personalbudget.data;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** V35: every budget keeps its savings threshold as the Sparen group's target; the scenario column goes. */
@Testcontainers
class ShareTargetsMigrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Test
    void theSavingsThresholdBecomesTheSparenTarget() {
        var db = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(db).target("34").load().migrate();
        var jdbc = JdbcClient.create(db);
        long a = scenario(jdbc, "Monatsbudget", true, "0.20");
        long b = scenario(jdbc, "Sparsam", false, "0.35");
        long sparenA = group(jdbc, a, "Sparen", "SAVINGS");
        long sparenB = group(jdbc, b, "Sparen", "SAVINGS");
        long fix = group(jdbc, a, "Fixkosten", "NORMAL");

        Flyway.configure().dataSource(db).load().migrate();

        assertThat(target(jdbc, sparenA)).containsEntry("percent", 20).containsEntry("base", "NET_AFTER_TAX")
                .containsEntry("mode", "AT_LEAST").containsEntry("pill", "ALWAYS");
        assertThat(target(jdbc, sparenB)).containsEntry("percent", 35);
        // other groups get no target
        assertThat(jdbc.sql("select count(*) from share_target where group_id = :g").param("g", fix)
                .query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from information_schema.columns where table_name='scenario' "
                + "and column_name='savings_threshold'").query(Long.class).single()).isZero();
    }

    private static long scenario(JdbcClient jdbc, String name, boolean base, String threshold) {
        return jdbc.sql("""
                insert into scenario (name, is_base, year, tax_civil_status, tax_denomination, tax_children,
                  savings_threshold) values (:n, :b, 2026, 'LEDIG', 'KONFESSIONSLOS', 0, :t::numeric) returning id""")
                .param("n", name).param("b", base).param("t", threshold).query(Long.class).single();
    }

    private static long group(JdbcClient jdbc, long scenario, String name, String kind) {
        return jdbc.sql("insert into budget_group (scenario_id, name, kind) values (:s, :n, :k) returning id")
                .param("s", scenario).param("n", name).param("k", kind).query(Long.class).single();
    }

    private static Map<String, Object> target(JdbcClient jdbc, long group) {
        return jdbc.sql("select percent, base, mode, pill from share_target where group_id = :g").param("g", group)
                .query().singleRow();
    }
}
