package ch.personalbudget.seed;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.ScenarioSettings;
import ch.personalbudget.data.ScenarioRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Year;
import java.util.List;

/**
 * The login belongs to the one user of the database. On an empty database that user is created, with an empty base
 * scenario "Monatsbudget" that is filled in through the app. With more than one user the start fails, because it would
 * be a guess whose data the password opens. Demo mode has its own users ({@link DemoSeeder}).
 */
@Component
@Order(2)
public class UserBootstrap implements ApplicationRunner {

    static final String USERNAME = "owner"; // internal only: nobody types or sees it
    private static final Logger log = LoggerFactory.getLogger(UserBootstrap.class);

    private final PeopleRepo people;
    private final ScenarioRepo scenarios;
    private final boolean demoMode;

    public UserBootstrap(PeopleRepo people, ScenarioRepo scenarios,
                         @Value("${app.seed-demo:false}") boolean demoMode) {
        this.people = people;
        this.scenarios = scenarios;
        this.demoMode = demoMode;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (demoMode) {
            return;
        }
        List<Long> ids = people.userIds();
        if (ids.size() > 1) {
            throw new IllegalStateException("The database has " + ids.size() + " users (app_user ids " + ids + "), but"
                    + " the login belongs to exactly one, and choosing would be a guess. Back up the database, remove"
                    + " the users that are not the real one, then start again (or go back to the previous version).");
        }
        if (ids.size() == 1) {
            return;
        }
        long user = people.insertUser(USERNAME);
        // an empty base scenario with neutral defaults; employer, municipality, tax table and costs come from the UI
        long base = scenarios.insert(user, true, new ScenarioSettings("Monatsbudget", null, Year.now().getValue(), true,
                null, "LEDIG", "KONFESSIONSLOS", 0, null, null, new BigDecimal("0.03"), BigDecimal.ZERO,
                new BigDecimal("5"), new BigDecimal("0.2"), BigDecimal.ZERO, 6, BigDecimal.ZERO));
        scenarios.insertGroup(base, "Sparen", true, 1000, "SAVINGS");
        log.info("Empty database: the user was created.");
    }
}
