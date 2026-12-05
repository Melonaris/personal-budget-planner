package ch.personalbudget.seed;

import ch.personalbudget.data.Rows.ScenarioSettings;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.data.SettingsRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;

/**
 * On an empty database: remembers the first use and creates an empty base scenario "Monatsbudget" that is filled in
 * through the app. Demo mode has its own data ({@link DemoSeeder}).
 */
@Component
@Order(2)
public class FirstStart implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FirstStart.class);

    private final SettingsRepo settings;
    private final ScenarioRepo scenarios;
    private final Clock clock;
    private final boolean demoMode;

    public FirstStart(SettingsRepo settings, ScenarioRepo scenarios, Clock clock,
                      @Value("${app.seed-demo:false}") boolean demoMode) {
        this.settings = settings;
        this.scenarios = scenarios;
        this.clock = clock;
        this.demoMode = demoMode;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (demoMode) {
            return;
        }
        settings.startTasksIfNew(clock.instant());
        if (scenarios.findBase().isPresent()) {
            return;
        }
        // neutral defaults; employer, municipality, tax table and costs come from the UI
        long base = scenarios.insert(true, new ScenarioSettings("Monatsbudget", null, LocalDate.now(clock).getYear(),
                true, null, "LEDIG", "KONFESSIONSLOS", 0, null, null, new BigDecimal("0.03"), BigDecimal.ZERO,
                new BigDecimal("5"), new BigDecimal("0.2"), BigDecimal.ZERO, 6, BigDecimal.ZERO));
        scenarios.insertGroup(base, "Sparen", true, 1000, "SAVINGS");
        log.info("Empty database: the base scenario was created.");
    }
}
