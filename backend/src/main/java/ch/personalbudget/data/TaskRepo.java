package ch.personalbudget.data;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/** To-do tasks. */
@Repository
public class TaskRepo {

    public record TaskRow(long id, String kind, int year, LocalDate dueOn, Instant doneAt) {
    }

    private static final String COLUMNS = "id, kind, year, due_on, done_at";

    private final JdbcClient jdbc;

    public TaskRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<TaskRow> list() {
        return jdbc.sql("select " + COLUMNS + " from task order by due_on, id").query(TaskRow.class).list();
    }

    public Optional<TaskRow> find(long id) {
        return jdbc.sql("select " + COLUMNS + " from task where id=:id")
                .param("id", id).query(TaskRow.class).optional();
    }

    public void insertIfMissing(String kind, int year, LocalDate dueOn) {
        jdbc.sql("insert into task (kind, year, due_on) values (:k,:y,:d) on conflict do nothing").param("k", kind)
                .param("y", year).param("d", dueOn).update();
    }

    /** done = a time, open again = null. False if the task does not exist. */
    public boolean setDone(long id, Instant doneAt) {
        return jdbc.sql("update task set done_at=:t where id=:id").param("id", id)
                .param("t", doneAt == null ? null : OffsetDateTime.ofInstant(doneAt, ZoneOffset.UTC)).update() > 0;
    }
}
