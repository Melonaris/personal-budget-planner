package ch.personalbudget.seed;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.ScenarioSettings;
import ch.personalbudget.data.Rows.TaxRowEntry;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.tax.TaxProfileService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;

import static ch.personalbudget.calc.Money.bd;

/**
 * Creates two invented demo users (profile "dev" only): "demo" with demo data and "demo-leer" with an empty budget. All numbers are made up.
 * Runs only if the demo user does not exist yet, so it never overwrites anything.
 */
@Component
@Order(1) // before UserBootstrap: where demo data is switched on, its user comes first
@ConditionalOnProperty(name = "app.seed-demo", havingValue = "true")
public class DemoSeeder implements ApplicationRunner {

    /** Invented. Without a birthday no tax tables are fetched, because the tax depends on the age. */
    private static final LocalDate BIRTHDAY = LocalDate.of(1990, 5, 15);

    private final PeopleRepo people;
    private final ScenarioRepo scenarios;
    private final PasswordEncoder encoder;
    private final TaxProfileService profiles;
    private final String username;
    private final String password;
    private final String emptyUsername;
    private final String emptyPassword;

    public DemoSeeder(PeopleRepo people, ScenarioRepo scenarios, PasswordEncoder encoder,
                      TaxProfileService profiles,
                      @Value("${app.demo.username}") String username, @Value("${app.demo.password}") String password,
                      @Value("${app.demo.empty-username}") String emptyUsername,
                      @Value("${app.demo.empty-password}") String emptyPassword) {
        this.people = people;
        this.scenarios = scenarios;
        this.encoder = encoder;
        this.profiles = profiles;
        this.username = username;
        this.password = password;
        this.emptyUsername = emptyUsername;
        this.emptyPassword = emptyPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (people.findUser(emptyUsername).isEmpty()) {
            createEmptyUser();
        }
        if (people.findUser(username).isPresent()) {
            return;
        }
        long user = people.insertUser(username, encoder.encode(password));
        people.setBirthday(user, BIRTHDAY); // before the tax profile below: the age is part of it
        java.time.LocalDate entry = java.time.LocalDate.of(2026, 1, 1);
        long employer = people.insertEmployer(user, new ch.personalbudget.data.Rows.EmployerData("Demo AG", entry,
                null, bd(6000), false, 12, java.util.List.of(), false));
        people.upsertDeduction(employer, entry, bd("0.053"), bd("0.011"), bd("0.002425"), bd(250));
        long mels = people.insertMunicipality(user, "Mels", "SG");
        people.insertMunicipality(user, "Hasle b. B.", "BE");

        ScenarioSettings settings = new ScenarioSettings("Monatsbudget", employer, 2026, false, mels, "LEDIG",
                "KONFESSIONSLOS", 0, null, null, bd("0.03"), bd(2), bd(5), bd("0.2"), bd(0), 6, bd(5000));
        long scenario = scenarios.insert(user, true, settings);
        scenarios.insertGroup(scenario, "Sparen", true, 1000, "SAVINGS");
        var row = scenarios.find(user, scenario).orElseThrow();

        var profile = profiles.profile(row);
        people.replaceTaxTable(user, mels, 2026, profile.hash(), profile.householdHash(), "MANUAL",
                demoTaxTable());

        scenarios.insertTarget(scenario, new ch.personalbudget.data.Rows.TargetRow(0, scenario, "Säule 3a", BigDecimal.ZERO, false, -1, null,
                "PRIMARY", bd(105), 12, null, null, null, false), -1);
        scenarios.insertTarget(scenario, "Notfallkonto", bd("0.5"), true, 0, null);
        scenarios.insertTarget(scenario, "Anlage Fonds", bd("0.25"), false, 1, null);
        scenarios.insertTarget(scenario, "Sparkonto", bd("0.25"), false, 2, null);

        long fix = scenarios.insertGroup(scenario, "Fixkosten", true, 0);
        item(fix, "Miete", "1400", 12, "FIXED", 1, true, 0);
        item(fix, "Krankenkasse", "400", 12, "FIXED", 1, true, 1);
        item(fix, "Hausrat", "480", 1, "FIXED", 1, false, 2);
        item(fix, "Strom", "360", 1, "SHARED", 2, true, 3);
        long life = scenarios.insertGroup(scenario, "Leben", true, 1);
        item(life, "Lebensmittel", "85", 12, "PER_WEEK", 1, true, 0);
        item(life, "Essen auswaerts", "20", 12, "PER_WORKDAY", 1, false, 1);
        long other = scenarios.insertGroup(scenario, "Weiteres", true, 2);
        item(other, "Abo", "60", 4, "FIXED", 1, false, 0);
    }

    /** The empty demo user always starts empty: whatever was entered before is deleted and the user is created anew. */
    @Transactional
    public void resetEmptyUser() {
        people.deleteUser(emptyUsername);
        createEmptyUser();
    }

    /** The second demo user: an empty budget like a real first start (only the Sparen group). */
    private void createEmptyUser() {
        long user = people.insertUser(emptyUsername, encoder.encode(emptyPassword));
        people.setBirthday(user, BIRTHDAY);
        long base = scenarios.insert(user, true, new ScenarioSettings("Monatsbudget", null, Year.now().getValue(), true,
                null, "LEDIG",
                "KONFESSIONSLOS", 0, null, null, bd("0.03"), bd(0), bd(5), bd("0.2"), bd(0), 6, bd(0)));
        scenarios.insertGroup(base, "Sparen", true, 1000, "SAVINGS");
    }

    private void item(long group, String name, String amount, int times, String kind, int sharedBy,
                      boolean essential, int order) {
        scenarios.insertItem(group, name, bd(amount), times, kind, sharedBy, true, essential, null, order, null);
    }

    /** Invented tax steps for the demo (income -> yearly tax), 40000 to 100000 in steps of 2500. */
    private static List<TaxRowEntry> demoTaxTable() {
        long[] tax = {2621, 2944, 3341, 3784, 4208, 4664, 5127, 5610, 6074, 6537, 7020, 7483, 7973, 8444, 8993,
                9523, 10055, 10604, 11135, 11686, 12256, 12846, 13464, 14072, 14704};
        List<TaxRowEntry> rows = new ArrayList<>();
        for (int i = 0; i < tax.length; i++) {
            rows.add(new TaxRowEntry(BigDecimal.valueOf(40000L + 2500L * i), BigDecimal.valueOf(tax[i])));
        }
        return rows;
    }
}
