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

/** V8 gives tax tables saved before the automatic fetch their household, so they can serve as an estimate. */
@Testcontainers
class HouseholdBackfillMigrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Test
    void oldTablesGetTheHouseholdOfTheScenarioThatMadeThem() throws Exception {
        var db = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(db).target("7").load().migrate();
        var jdbc = JdbcClient.create(db);
        long user = jdbc.sql("insert into app_user (username, password_hash) values ('a','x') returning id")
                .query(Long.class).single();
        long municipality = jdbc.sql("insert into municipality (user_id, name) values (:u,'Mels') returning id")
                .param("u", user).query(Long.class).single();
        jdbc.sql("insert into scenario (user_id, name, is_base, year, municipality_id) values (:u,'Monatsbudget',true,2026,:m)")
                .param("u", user).param("m", municipality).update();
        // an old-style table: profile hash = sha256(civil|denomination|children|partner|wealth), no household hash
        String oldHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest("LEDIG|KONFESSIONSLOS|0||".getBytes(StandardCharsets.UTF_8)));
        jdbc.sql("insert into tax_table (user_id, municipality_id, year, profile_hash, status, origin) "
                        + "values (:u,:m,2020,:h,'OK','MANUAL')")
                .param("u", user).param("m", municipality).param("h", oldHash).update();

        Flyway.configure().dataSource(db).target("8").load().migrate();

        // at that time the household hash still held the (empty) partner income
        assertThat(jdbc.sql("select household_hash from tax_table").query(String.class).single())
                .isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest("LEDIG|KONFESSIONSLOS|0|".getBytes(StandardCharsets.UTF_8))));
    }
}
