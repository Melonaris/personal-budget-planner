package ch.personalbudget.tax;

import ch.personalbudget.data.PeopleRepo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * How many requests may go to the ESTV in any rolling hour (default 61: one municipality's income and wealth
 * table). The requests are kept in the database, so a restart does not forget them.
 */
@Component
public class RequestBudget {

    static final Duration WINDOW = Duration.ofHours(1);

    private final PeopleRepo people;
    private final Clock clock;
    private final int perHour;

    public RequestBudget(PeopleRepo people, Clock clock, @Value("${app.tax.max-requests-per-hour:61}") int perHour) {
        if (perHour < 1) {
            throw new IllegalArgumentException("app.tax.max-requests-per-hour must be at least 1");
        }
        this.people = people;
        this.clock = clock;
        this.perHour = perHour;
    }

    public int perHour() {
        return perHour;
    }

    /** How long until the next request is allowed; zero if it is allowed now. */
    public Duration waitTime() {
        Instant now = clock.instant();
        List<Instant> recent = recent();
        return QueueForecast.waitFor(recent, perHour, now);
    }

    /** Writes down that a request goes out now. */
    public void record() {
        Instant now = clock.instant();
        people.recordEstvRequest(now);
        people.deleteEstvRequestsBefore(now.minus(WINDOW.multipliedBy(2)));
    }

    /** The requests of the last hour, oldest first. */
    public List<Instant> recent() {
        return people.estvRequestsSince(clock.instant().minus(WINDOW));
    }
}
