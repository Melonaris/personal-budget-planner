package ch.personalbudget.web;

import ch.personalbudget.data.TaskRepo.TaskRow;
import ch.personalbudget.task.TaskService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** The task list ("Aufgaben"). */
@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private final TaskService tasks;

    public TaskController(TaskService tasks) {
        this.tasks = tasks;
    }

    @GetMapping
    public TaskService.Overview list() {
        return tasks.overview();
    }

    @PostMapping("/{id}/done")
    public TaskRow done(@PathVariable long id) {
        return tasks.setDone(id, true).orElseThrow(TaskController::notFound);
    }

    @PostMapping("/{id}/reopen")
    public TaskRow reopen(@PathVariable long id) {
        return tasks.setDone(id, false).orElseThrow(TaskController::notFound);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND");
    }
}
