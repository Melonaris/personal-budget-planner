package ch.personalbudget.seed;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.ScenarioSettings;
import ch.personalbudget.data.Rows.TaxRowEntry;
import ch.personalbudget.data.Rows.WealthRowEntry;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.data.SettingsRepo;
import ch.personalbudget.tax.TaxProfileService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;

import static ch.personalbudget.calc.Money.bd;

/**
 * Demo mode (profile "dev") only: invented data, filled or empty. The app has one person, so there is one set of data:
 * "empty" replaces it with an empty budget each time, "data" brings the filled demo back if the empty one is there and
 * otherwise keeps it with its changes. Because this deletes data, demo mode refuses a database that holds data it did
 * not put there. All numbers are made up.
 */
@Component
@Order(1)
@ConditionalOnProperty(name = "app.seed-demo", havingValue = "true")
public class DemoSeeder implements ApplicationRunner {

    /** Invented. Without a birthday no tax tables are fetched, because the tax depends on the age. */
    private static final LocalDate BIRTHDAY = LocalDate.of(1990, 5, 15);
    private static final String DATA = "data";
    private static final String EMPTY = "empty";

    private final PeopleRepo people;
    private final ScenarioRepo scenarios;
    private final SettingsRepo settings;
    private final TaxProfileService profiles;
    private final JdbcClient jdbc;
    private final Clock clock;

    public DemoSeeder(PeopleRepo people, ScenarioRepo scenarios, SettingsRepo settings, TaxProfileService profiles,
                      JdbcClient jdbc, Clock clock) {
        this.people = people;
        this.scenarios = scenarios;
        this.settings = settings;
        this.profiles = profiles;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (settings.demoData().isPresent()) {
            return; // never overwrites anything at startup
        }
        if (holdsData()) {
            throw new IllegalStateException("Demo mode refuses to start: the database holds data that is not demo data."
                    + " Demo mode deletes data; it only runs on an empty database or its own (remove the \"dev\" profile).");
        }
        createData();
    }

    /** The filled demo, as it is if it is already there. */
    @Transactional
    public synchronized void showData() {
        if (!DATA.equals(ownData())) {
            clear();
            createData();
        }
    }

    /** The empty demo always starts empty: whatever was entered before is deleted. */
    @Transactional
    public synchronized void showEmpty() {
        ownData();
        clear();
        createEmpty();
    }

    /** What the database holds, only if demo mode put it there: the guard in front of every deletion. */
    private String ownData() {
        return settings.demoData().orElseThrow(() -> new IllegalStateException("not a demo database"));
    }

    private boolean holdsData() {
        return jdbc.sql("""
                select exists (select 1 from scenario) or exists (select 1 from employer)
                  or exists (select 1 from municipality) or exists (select 1 from account)
                  or exists (select 1 from credit) or exists (select 1 from salary_change)
                  or exists (select 1 from ledger_entry) or exists (select 1 from app_settings)""")
                .query(Boolean.class).single();
    }

    private void clear() {
        // sessions stay: they belong to the browser, not to the data
        jdbc.sql("""
                truncate scenario, employer, municipality, account, credit, salary_change, ledger_entry, task,
                  tax_table, wealth_table, estv_request, app_settings cascade""").update();
    }

    private void createData() {
        start(DATA);
        java.time.LocalDate entry = java.time.LocalDate.of(2026, 1, 1);
        long employer = people.insertEmployer(new ch.personalbudget.data.Rows.EmployerData("Demo AG", entry,
                null, bd(6000), false, 12, java.util.List.of(), false, bd(100)));
        people.upsertDeduction(employer, entry, bd("0.053"), bd("0.011"), bd("0.002425"), bd(250));
        long mels = people.insertMunicipality("Mels", "SG");
        people.insertMunicipality("Hasle b. B.", "BE");

        ScenarioSettings scenarioSettings = new ScenarioSettings("Monatsbudget", employer, 2026, false, mels, "LEDIG",
                "KONFESSIONSLOS", 0, null, bd("0.03"), bd(2), bd(5), bd("0.2"), bd(0), 6, bd(5000));
        long scenario = scenarios.insert(true, scenarioSettings);
        scenarios.insertGroup(scenario, "Sparen", true, 1000, "SAVINGS");
        var row = scenarios.find(scenario).orElseThrow();

        // one invented income table and one invented wealth table for every municipality: the demo needs no ESTV
        var profile = profiles.profile(row);
        for (var municipality : people.municipalities()) {
            people.replaceTaxTable(municipality.id(), 2026, profile.hash(), profile.householdHash(), "DEMO",
                    demoTaxTable());
            people.replaceWealthTable(municipality.id(), 2026, profile.householdHash(), demoWealthTable());
        }

        scenarios.insertTarget(scenario, new ch.personalbudget.data.Rows.TargetRow(0, scenario, "Säule 3a", BigDecimal.ZERO, false, -1, null,
                "PRIMARY", bd(105), 12, null, null, null, false, null, false), -1);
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

    /** An empty budget like a real first start (only the Sparen group), with the demo birthday. */
    private void createEmpty() {
        start(EMPTY);
        long base = scenarios.insert(true, new ScenarioSettings("Monatsbudget", null, Year.now(clock).getValue(), true,
                null, "LEDIG",
                "KONFESSIONSLOS", 0, null, bd("0.03"), bd(0), bd(5), bd("0.2"), bd(0), 6, bd(0)));
        scenarios.insertGroup(base, "Sparen", true, 1000, "SAVINGS");
    }

    private void start(String which) {
        settings.setDemoData(which);
        settings.startTasksIfNew(clock.instant());
        settings.setBirthday(BIRTHDAY); // before the tax profile: the age is part of it
    }

    private void item(long group, String name, String amount, int times, String kind, int sharedBy,
                      boolean essential, int order) {
        scenarios.insertItem(group, name, bd(amount), times, kind, sharedBy, true, essential, null, order, null);
    }

    /**
     * Invented wealth tax for the demo, in steps of CHF 20'000 up to 600'000: straight lines between a few
     * points that look like a real municipality (no tax up to the allowance, then a rising tax).
     */
    static List<WealthRowEntry> demoWealthTable() {
        long[][] points = {{0, 0}, {75000, 0}, {100000, 98}, {150000, 293}, {225000, 587}, {500000, 1662},
                {600000, 2053}};
        List<WealthRowEntry> rows = new ArrayList<>();
        for (long wealth = 20000; wealth <= 600000; wealth += 20000) {
            double tax = 0;
            for (int i = 1; i < points.length; i++) {
                if (wealth <= points[i][0]) {
                    double part = (double) (wealth - points[i - 1][0]) / (points[i][0] - points[i - 1][0]);
                    tax = points[i - 1][1] + part * (points[i][1] - points[i - 1][1]);
                    break;
                }
            }
            rows.add(new WealthRowEntry(BigDecimal.valueOf(wealth), BigDecimal.valueOf(Math.round(tax))));
        }
        return rows;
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
