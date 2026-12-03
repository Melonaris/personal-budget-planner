package ch.personalbudget.task;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Creates due tasks at startup and shortly after midnight. (Opening the task list does it as well.) */
@Component
public class TaskScheduler {

    private static final Logger log = LoggerFactory.getLogger(TaskScheduler.class);

    private final TaskService tasks;

    public TaskScheduler(TaskService tasks) {
        this.tasks = tasks;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void atStartup() {
        create();
    }

    @Scheduled(cron = "0 20 0 * * *")
    public void create() {
        try {
            tasks.ensureDueForAll();
        } catch (RuntimeException e) {
            log.error("Creating tasks failed", e);
        }
    }
}
