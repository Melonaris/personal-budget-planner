package ch.personalbudget.security;

/** The logged-in person. Carries the database id so controllers can scope every query to the user. */
public record AppUser(long id) {
}
