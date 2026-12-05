package ch.personalbudget.task;

import java.time.LocalDate;
import java.util.List;

/**
 * One kind of task. A rule says which tasks exist for a user on a given day; the service creates the missing
 * ones. New kinds of tasks are added as a new rule (a Spring bean), nothing else has to change in the backend.
 */
public interface TaskRule {

    /** A task that should exist. kind + year identify it; dueOn is the day it starts to show. */
    record Wanted(String kind, int year, LocalDate dueOn) {
    }

    /**
     * All tasks that are due on {@code today} for a user who exists since {@code userSince}.
     * birthday is the user's birthday, or null if it is not set.
     */
    List<Wanted> wanted(LocalDate today, LocalDate userSince, LocalDate birthday);
}
