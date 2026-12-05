package ch.personalbudget.data;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

/** The app's own settings, one row per key in app_settings. All keys and their text forms are defined here. */
@Repository
public class SettingsRepo {

    /** yyyy-MM-dd; no row while none is entered. */
    private static final String BIRTHDAY = "birthday";
    /** When the app was first used (ISO instant). No tasks are created for dates before it. */
    private static final String TASKS_SINCE = "tasks_since";
    /** Demo mode only: which demo data the database holds. A real database never has this row. */
    private static final String DEMO = "demo";

    private final JdbcClient jdbc;

    public SettingsRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public LocalDate birthday() {
        return get(BIRTHDAY).map(LocalDate::parse).orElse(null);
    }

    /** null removes it. */
    public void setBirthday(LocalDate birthday) {
        if (birthday == null) {
            jdbc.sql("delete from app_settings where key=:k").param("k", BIRTHDAY).update();
        } else {
            put(BIRTHDAY, birthday.toString());
        }
    }

    public Optional<Instant> tasksSince() {
        return get(TASKS_SINCE).map(Instant::parse);
    }

    /** Remembers the first use; later calls change nothing. */
    public void startTasksIfNew(Instant now) {
        jdbc.sql("insert into app_settings (key, value) values (:k,:v) on conflict (key) do nothing")
                .param("k", TASKS_SINCE).param("v", now.toString()).update();
    }

    public Optional<String> demoData() {
        return get(DEMO);
    }

    public void setDemoData(String which) {
        put(DEMO, which);
    }

    private Optional<String> get(String key) {
        return jdbc.sql("select value from app_settings where key=:k").param("k", key).query(String.class).optional();
    }

    private void put(String key, String value) {
        jdbc.sql("insert into app_settings (key, value) values (:k,:v) on conflict (key) do update set value=:v")
                .param("k", key).param("v", value).update();
    }
}
