package ch.personalbudget.data;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/** V30: the household hash loses the partner income, the column goes, the wealth tables and the request log appear. */
@Testcontainers
class WealthTablesMigrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    private static String sha(String text) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void oldTablesKeepTheirRowsAndGetTheHouseholdWithoutPartnerIncome() throws Exception {
        var db = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(db).target("29").load().migrate();
        var jdbc = JdbcClient.create(db);
        long municipality = jdbc.sql("insert into municipality (name) values ('Mels') returning id")
                .query(Long.class).single();
        jdbc.sql("""
                insert into scenario (name, is_base, year, municipality_id, tax_civil_status, tax_denomination,
                  tax_children, tax_partner_income) values ('Monatsbudget', true, 2026, :m, 'VERHEIRATET', 'REFORMIERT', 2, 40000),
                  ('Ohne', false, 2026, :m, 'LEDIG', 'KONFESSIONSLOS', 0, null)""")
                .param("m", municipality).update();
        // as the tax profile hashed it then: sha256(civil|denomination|children|partner income)
        String married = sha("VERHEIRATET|REFORMIERT|2|40000");
        String single = sha("LEDIG|KONFESSIONSLOS|0|");
        for (String[] t : new String[][]{{"p1", married, "2025"}, {"p2", single, "2024"}, {"p3", "other", "2023"}}) {
            jdbc.sql("insert into tax_table (municipality_id, year, profile_hash, household_hash, status, origin) "
                            + "values (:m, :y, :p, :h, 'OK', 'AUTO')")
                    .param("m", municipality).param("y", Integer.parseInt(t[2])).param("p", t[0]).param("h", t[1]).update();
        }
        jdbc.sql("insert into tax_row (tax_table_id, income, tax) select id, 65000, 100 from tax_table").update();

        Flyway.configure().dataSource(db).load().migrate();

        assertThat(jdbc.sql("select household_hash from tax_table where profile_hash='p1'").query(String.class).single())
                .isEqualTo(sha("VERHEIRATET|REFORMIERT|2"));
        assertThat(jdbc.sql("select household_hash from tax_table where profile_hash='p2'").query(String.class).single())
                .isEqualTo(sha("LEDIG|KONFESSIONSLOS|0"));
        // a table no scenario explains is left as it was
        assertThat(jdbc.sql("select household_hash from tax_table where profile_hash='p3'").query(String.class).single())
                .isEqualTo("other");
        assertThat(jdbc.sql("select count(*) from tax_row").query(Long.class).single()).isEqualTo(3);
        assertThat(jdbc.sql("select count(*) from information_schema.columns where table_name='scenario' "
                + "and column_name='tax_partner_income'").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from scenario").query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void theWealthTablesAndTheRequestLogWorkAndFollowTheirMunicipality() {
        var db = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(db).load().migrate();
        var jdbc = JdbcClient.create(db);
        long m = jdbc.sql("insert into municipality (name) values ('Sargans') returning id").query(Long.class).single();
        long t = jdbc.sql("insert into wealth_table (municipality_id, year, household_hash) values (:m,2026,'h') returning id")
                .param("m", m).query(Long.class).single();
        jdbc.sql("insert into wealth_row (wealth_table_id, wealth, tax) values (:t, 20000, 0), (:t, 40000, 12.5)")
                .param("t", t).update();
        assertThat(jdbc.sql("select status from wealth_table where id=:t").param("t", t).query(String.class).single())
                .isEqualTo("FETCHING");
        jdbc.sql("insert into estv_request (at) values (now())").update();
        assertThat(jdbc.sql("select count(*) from estv_request").query(Long.class).single()).isEqualTo(1);
        // one table per municipality, year and household
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc
                .sql("insert into wealth_table (municipality_id, year, household_hash) values (:m,2026,'h')")
                .param("m", m).update()).isInstanceOf(Exception.class);
        jdbc.sql("delete from municipality where id=:m").param("m", m).update();
        assertThat(jdbc.sql("select count(*) from wealth_row").query(Long.class).single()).isZero();
    }
}
