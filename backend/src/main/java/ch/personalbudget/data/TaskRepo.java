package ch.personalbudget.data;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/** Tasks of a user. Every lookup is scoped to the user. */
@Repository
public class TaskRepo {

    public record TaskRow(long id, long userId, String kind, int year, LocalDate dueOn, Instant doneAt) {
    }

    private static final String COLUMNS = "id, user_id, kind, year, due_on, done_at";

    private final JdbcClient jdbc;

    public TaskRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<TaskRow> list(long userId) {
        return jdbc.sql("select " + COLUMNS + " from task where user_id=:u order by due_on, id")
                .param("u", userId).query(TaskRow.class).list();
    }

    public Optional<TaskRow> find(long userId, long id) {
        return jdbc.sql("select " + COLUMNS + " from task where id=:id and user_id=:u")
                .param("id", id).param("u", userId).query(TaskRow.class).optional();
    }

    public void insertIfMissing(long userId, String kind, int year, LocalDate dueOn) {
        jdbc.sql("insert into task (user_id, kind, year, due_on) values (:u,:k,:y,:d) on conflict do nothing")
                .param("u", userId).param("k", kind).param("y", year).param("d", dueOn).update();
    }

    /** done = a time, open again = null. False if the task does not exist for this user. */
    public boolean setDone(long userId, long id, Instant doneAt) {
        return jdbc.sql("update task set done_at=:t where id=:id and user_id=:u").param("id", id).param("u", userId)
                .param("t", doneAt == null ? null : OffsetDateTime.ofInstant(doneAt, ZoneOffset.UTC)).update() > 0;
    }
}
