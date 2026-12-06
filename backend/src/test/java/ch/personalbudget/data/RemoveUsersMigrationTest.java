package ch.personalbudget.data;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V28 removes the users: on a database as 1.3.0 (V26) and as 2.0.0 (V27) left it, with rows in every table, all rows
 * and values stay apart from the removed columns, and the keys keep their meaning. Invented data.
 */
@Testcontainers
class RemoveUsersMigrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    private JdbcClient jdbc;

    private List<String> tables() {
        return jdbc.sql("select table_name from information_schema.tables where table_schema='public' "
                + "and table_name <> 'flyway_schema_history' order by table_name").query(String.class).list();
    }

    /** Every row of a table as JSON text (all columns but user_id), in a stable order. */
    private List<String> rows(String table) {
        return jdbc.sql("select (to_jsonb(t) - 'user_id')::text from " + table + " t order by 1")
                .query(String.class).list();
    }

    private void insertEverywhere(long user, boolean sessions) {
        String u = String.valueOf(user);
        for (String sql : List.of(
                "insert into employer (id,user_id,name,start_date,base_gross_monthly) values (11," + u + ",'Test AG','2026-01-01',6000.05)",
                "insert into employer_deduction (employer_id,valid_from,ahv_rate,alv_rate,nbu_rate,pk_monthly) values (11,'2026-01-01',0.053,0.011,0.002425,250.35)",
                "insert into employer_bonus (employer_id,valid_from,amount) values (11,'2026-02-01',100.10)",
                "insert into municipality (id,user_id,name,estv_id,canton) values (12," + u + ",'Mels','123','SG')",
                "insert into scenario (id,user_id,name,is_base,employer_id,year,municipality_id) values (13," + u + ",'Monatsbudget',true,11,2026,12), (14," + u + ",'Plan B',false,null,2027,null)",
                "insert into account (id,user_id,name,bank,sort_order) values (15," + u + ",'Lohnkonto','Testbank',0)",
                "insert into budget_group (id,scenario_id,name,sort_order) values (16,13,'Fixkosten',0)",
                "insert into budget_item (group_id,name,amount,account_id) values (16,'Miete',1400.1234,15)",
                "insert into savings_target (scenario_id,name,share,account_id) values (13,'Sparkonto',1,15)",
                "insert into credit (id,user_id,name,yearly_rate,repayment_start,runtime_months,account_id) values (17," + u + ",'Studium',0.01,'2030-01-01',120,15)",
                "insert into credit_draw (credit_id,draw_date,amount) values (17,'2026-03-01',1000)",
                "insert into scenario_credit (scenario_id,credit_id,active) values (14,17,false)",
                "insert into salary_change (user_id,employer_id,effective_on,gross_monthly,position,change_type) values (" + u + ",11,'2026-06-01',6500,'Lead','RAISE')",
                "insert into ledger_entry (user_id,fund,kind,entry_date,amount,note) values (" + u + ",'Sparkonto','OPENING','2026-01-01',5000.55,'Start'), (" + u + ",'Sparkonto','MONTHLY','2026-01-31',10,null)",
                "insert into task (user_id,kind,year,due_on,done_at) values (" + u + ",'YEAR_END_CHECK',2025,'2025-12-31','2026-01-02T10:00:00Z')",
                "insert into tax_table (id,user_id,municipality_id,year,profile_hash) values (18," + u + ",12,2026,'h')",
                "insert into tax_row (tax_table_id,income,tax) values (18,65000,5000)")) {
            jdbc.sql(sql).update();
        }
        if (sessions) {
            jdbc.sql("insert into auth_session (token_hash,user_id,created_at,expires_at) values ('abc'," + u
                    + ",now(),now() + interval '1 hour')").update();
        }
    }

    private DriverManagerDataSource freshDatabaseAt(String version) {
        var db = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        jdbc = JdbcClient.create(db);
        jdbc.sql("drop schema public cascade").update();
        jdbc.sql("create schema public").update();
        Flyway.configure().dataSource(db).target(version).load().migrate();
        return db;
    }

    /** Up to the migration that removes the users (28): later migrations add columns and would change the rows. */
    private static void migrateAll(DriverManagerDataSource db) {
        Flyway.configure().dataSource(db).group(true).target("28").load().migrate();
    }

    @ParameterizedTest
    @ValueSource(strings = {"26", "27"}) // 1.3.0 and 2.0.0
    void everyRowAndValueStaysAndTheUsersAreGone(String version) {
        var db = freshDatabaseAt(version);
        jdbc.sql("select setval('app_user_id_seq', 6)").query(Long.class).single(); // an id that is not 1
        long user = jdbc.sql("insert into app_user (username, password_hash, birthday, split_items, created_at) values "
                + "('someone','{bcrypt}x','1991-07-04',true,'2026-01-03 09:12:44.5123+00') returning id")
                .query(Long.class).single();
        insertEverywhere(user, "27".equals(version));

        Map<String, List<String>> before = new LinkedHashMap<>();
        for (String table : tables()) {
            if (!table.equals("app_user")) {
                before.put(table, rows(table));
                if (!table.equals("auth_session")) {
                    assertThat(before.get(table)).as("test data in " + table).isNotEmpty();
                }
            }
        }

        migrateAll(db);

        before.forEach((table, rows) -> assertThat(rows(table)).as(table).isEqualTo(rows));
        assertThat(tables()).doesNotContain("app_user").contains("app_settings", "auth_session");
        assertThat(jdbc.sql("select count(*) from information_schema.columns where table_schema='public' "
                + "and column_name='user_id'").query(Long.class).single()).isZero();

        var settings = new SettingsRepo(jdbc);
        assertThat(settings.birthday()).hasToString("1991-07-04");
        assertThat(settings.tasksSince()).contains(Instant.parse("2026-01-03T09:12:44.512300Z"));
        assertThat(jdbc.sql("select key from app_settings order by key").query(String.class).list())
                .containsExactly("birthday", "tasks_since");

        // every key that included user_id is there again without it
        assertThat(jdbc.sql("select regexp_replace(indexdef, '^CREATE (UNIQUE )?INDEX \\S+ ON public\\.', '\\1') "
                + "from pg_indexes where schemaname='public'").query(String.class).list())
                .contains("UNIQUE municipality USING btree (name)", "UNIQUE scenario USING btree (name)",
                        "UNIQUE scenario USING btree (is_base) WHERE is_base", "UNIQUE account USING btree (name)",
                        "UNIQUE credit USING btree (name)", "UNIQUE task USING btree (kind, year)",
                        "salary_change USING btree (effective_on)", "ledger_entry USING btree (entry_date, id)",
                        "UNIQUE ledger_entry USING btree (fund, entry_date) WHERE ((kind)::text = 'MONTHLY'::text)");
        for (String duplicate : List.of(
                "insert into municipality (name) values ('Mels')",
                "insert into scenario (name,year) values ('Plan B',2026)",
                "insert into scenario (name,year,is_base) values ('Zweite Basis',2026,true)",
                "insert into account (name) values ('Lohnkonto')",
                "insert into credit (name,yearly_rate,repayment_start,runtime_months) values ('Studium',0,'2030-01-01',1)",
                "insert into task (kind,year,due_on) values ('YEAR_END_CHECK',2025,'2025-12-31')",
                "insert into ledger_entry (fund,kind,entry_date,amount) values ('Sparkonto','MONTHLY','2026-01-31',1)")) {
            assertThatThrownBy(() -> jdbc.sql(duplicate).update()).as(duplicate)
                    .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"26", "27"})
    void twoUsersStopTheMigrationAndNothingChanges(String version) {
        var db = freshDatabaseAt(version);
        jdbc.sql("insert into app_user (username, password_hash) values ('a','x'),('b','x')").update();
        List<String> tables = tables();
        List<String> users = jdbc.sql("select to_jsonb(u)::text from app_user u order by 1").query(String.class).list();

        assertThatThrownBy(() -> migrateAll(db)).hasMessageContaining("The database has 2 users");

        assertThat(tables()).isEqualTo(tables);
        assertThat(jdbc.sql("select to_jsonb(u)::text from app_user u order by 1").query(String.class).list())
                .isEqualTo(users);
        assertThat(jdbc.sql("select max(version::int) from flyway_schema_history").query(Integer.class).single())
                .isEqualTo(Integer.valueOf(version));
    }
}
