package ch.personalbudget.task;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.TaskRepo;
import ch.personalbudget.data.TaskRepo.TaskRow;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Creates the tasks that are due and lists them. Every task belongs to one user. */
@Service
public class TaskService {

    /** Open tasks (oldest first) and done tasks (newest first). */
    public record Overview(List<TaskRow> open, List<TaskRow> done) {
    }

    private final TaskRepo tasks;
    private final PeopleRepo people;
    private final List<TaskRule> rules;
    private final Clock clock;

    public TaskService(TaskRepo tasks, PeopleRepo people, List<TaskRule> rules, Clock clock) {
        this.tasks = tasks;
        this.people = people;
        this.rules = rules;
        this.clock = clock;
    }

    /** Creates the tasks that are due today and do not exist yet (done tasks are never created again). */
    public void ensureDue(long userId) {
        LocalDate today = LocalDate.now(clock);
        LocalDate since = people.createdOn(userId, clock.getZone());
        LocalDate birthday = people.birthday(userId);
        for (TaskRule rule : rules) {
            for (TaskRule.Wanted w : rule.wanted(today, since, birthday)) {
                tasks.insertIfMissing(userId, w.kind(), w.year(), w.dueOn());
            }
        }
    }

    public Overview overview(long userId) {
        ensureDue(userId);
        List<TaskRow> all = tasks.list(userId);
        return new Overview(all.stream().filter(t -> t.doneAt() == null).toList(),
                all.stream().filter(t -> t.doneAt() != null)
                        .sorted((a, b) -> b.doneAt().compareTo(a.doneAt())).toList());
    }

    /** Marks a task done or open again. Empty if the task does not exist for this user. */
    public Optional<TaskRow> setDone(long userId, long id, boolean done) {
        return tasks.setDone(userId, id, done ? clock.instant() : null) ? tasks.find(userId, id) : Optional.empty();
    }

    /** Called every night and at startup, for all users. */
    public void ensureDueForAll() {
        for (long userId : people.userIds()) {
            ensureDue(userId);
        }
    }
}
