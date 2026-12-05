package ch.personalbudget.data;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** V27 adds the sessions and leaves the user and everything that belongs to them as it was. */
@Testcontainers
class PasswordLoginMigrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Test
    void theUserKeepsIdHashAndData() {
        var db = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(db).target("26").load().migrate();
        var jdbc = JdbcClient.create(db);
        jdbc.sql("select setval('app_user_id_seq', 6)").query(Long.class).single(); // an id that is not 1
        long user = jdbc.sql("insert into app_user (username, password_hash) values ('someone','{bcrypt}x') returning id")
                .query(Long.class).single();
        jdbc.sql("insert into account (user_id, name) values (:u,'Lohnkonto')").param("u", user).update();
        List<Map<String, Object>> users = jdbc.sql("select * from app_user").query().listOfRows();
        List<Map<String, Object>> accounts = jdbc.sql("select * from account").query().listOfRows();

        Flyway.configure().dataSource(db).target("27").load().migrate();

        assertThat(user).isEqualTo(7);
        assertThat(jdbc.sql("select * from app_user").query().listOfRows()).isEqualTo(users);
        assertThat(jdbc.sql("select * from account").query().listOfRows()).isEqualTo(accounts);
        assertThat(jdbc.sql("select count(*) from auth_session").query(Long.class).single()).isZero();
    }
}
