package ch.personalbudget.tax;

import ch.personalbudget.data.PeopleRepo;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Looks for missing tax tables once at startup and then every night. A table that failed is only retried when
 * its retry time has passed (see {@link TaxFetchService#due}): about twice a month while a new year's rates
 * are not published, so the check for the new year stops by itself as soon as the table exists.
 */
@Component
public class TaxFetchScheduler {

    private final TaxFetchService fetch;
    private final PeopleRepo people;

    public TaxFetchScheduler(TaxFetchService fetch, PeopleRepo people) {
        this.fetch = fetch;
        this.people = people;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void atStartup() {
        checkAll();
    }

    @Scheduled(cron = "0 30 3 * * *")
    public void checkAll() {
        for (long userId : people.userIds()) {
            fetch.requestCheck(userId, false);
        }
    }
}
