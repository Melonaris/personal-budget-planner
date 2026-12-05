package ch.personalbudget.task;

import ch.personalbudget.data.SettingsRepo;
import ch.personalbudget.data.TaskRepo;
import ch.personalbudget.data.TaskRepo.TaskRow;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Creates the tasks that are due and lists them. */
@Service
public class TaskService {

    /** Open tasks (oldest first) and done tasks (newest first). */
    public record Overview(List<TaskRow> open, List<TaskRow> done) {
    }

    private final TaskRepo tasks;
    private final SettingsRepo settings;
    private final List<TaskRule> rules;
    private final Clock clock;

    public TaskService(TaskRepo tasks, SettingsRepo settings, List<TaskRule> rules, Clock clock) {
        this.tasks = tasks;
        this.settings = settings;
        this.rules = rules;
        this.clock = clock;
    }

    /** Creates the tasks that are due today and do not exist yet (done tasks are never created again). */
    public void ensureDue() {
        LocalDate today = LocalDate.now(clock);
        Instant firstUse = settings.tasksSince().orElse(null);
        if (firstUse == null) {
            return; // the app was never started on this database (FirstStart sets it)
        }
        LocalDate since = LocalDate.ofInstant(firstUse, clock.getZone());
        LocalDate birthday = settings.birthday();
        for (TaskRule rule : rules) {
            for (TaskRule.Wanted w : rule.wanted(today, since, birthday)) {
                tasks.insertIfMissing(w.kind(), w.year(), w.dueOn());
            }
        }
    }

    public Overview overview() {
        ensureDue();
        List<TaskRow> all = tasks.list();
        return new Overview(all.stream().filter(t -> t.doneAt() == null).toList(),
                all.stream().filter(t -> t.doneAt() != null)
                        .sorted((a, b) -> b.doneAt().compareTo(a.doneAt())).toList());
    }

    /** Marks a task done or open again. Empty if the task does not exist. */
    public Optional<TaskRow> setDone(long id, boolean done) {
        return tasks.setDone(id, done ? clock.instant() : null) ? tasks.find(id) : Optional.empty();
    }
}
