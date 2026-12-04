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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Year;

/**
 * Creates the first real user from APP_ADMIN_USERNAME and APP_ADMIN_PASSWORD (set in .env), but only while the user
 * table is empty. There is no sign-up page, so this is the only way to get a login without the demo profile.
 * The password is stored as a bcrypt hash; the plain value is never written anywhere by the app.
 * The new user gets an empty base scenario "Monatsbudget" that is filled in through the app.
 */
@Component
@Order(2)
public class UserBootstrap implements ApplicationRunner {

    static final int MIN_PASSWORD_LENGTH = 12;
    private static final Logger log = LoggerFactory.getLogger(UserBootstrap.class);

    private final PeopleRepo people;
    private final ScenarioRepo scenarios;
    private final PasswordEncoder encoder;
    private final String username;
    private final String password;

    public UserBootstrap(PeopleRepo people, ScenarioRepo scenarios, PasswordEncoder encoder,
                         @Value("${app.admin.username:}") String username,
                         @Value("${app.admin.password:}") String password) {
        this.people = people;
        this.scenarios = scenarios;
        this.encoder = encoder;
        this.username = username == null ? "" : username.trim();
        this.password = password == null ? "" : password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (username.isEmpty() && password.isEmpty()) {
            return; // not configured: nothing to do
        }
        if (username.isEmpty() || password.length() < MIN_PASSWORD_LENGTH) {
            // fail fast with a clear message instead of starting with a weak or half-set login
            throw new IllegalStateException("APP_ADMIN_USERNAME must be set and APP_ADMIN_PASSWORD needs at least "
                    + MIN_PASSWORD_LENGTH + " characters");
        }
        if (people.countUsers() > 0) {
            log.info("Users exist already: the admin from the environment is not created.");
            return;
        }
        long user = people.insertUser(username, encoder.encode(password));
        // an empty base scenario with neutral defaults; employer, municipality, tax table and costs come from the UI
        long base = scenarios.insert(user, true, new ScenarioSettings("Monatsbudget", null, Year.now().getValue(), true, null,
                "LEDIG", "KONFESSIONSLOS", 0, null, null, new BigDecimal("0.03"), BigDecimal.ZERO,
                new BigDecimal("5"), new BigDecimal("0.2"), BigDecimal.ZERO, 6, BigDecimal.ZERO));
        scenarios.insertGroup(base, "Sparen", true, 1000, "SAVINGS");
        log.info("First user '{}' created.", username);
    }
}
