package ch.personalbudget.calc;

import ch.personalbudget.calc.Model.AmountKind;
import ch.personalbudget.calc.Model.Group;
import ch.personalbudget.calc.Model.Interval;
import ch.personalbudget.calc.Model.Item;
import ch.personalbudget.calc.Model.Params;
import ch.personalbudget.calc.Model.Salary;
import ch.personalbudget.calc.Model.SavingsPlan;
import ch.personalbudget.calc.Model.SavingsTarget;
import ch.personalbudget.calc.Model.TaxRow;
import ch.personalbudget.calc.Model.TaxTable;

import java.util.List;

import static ch.personalbudget.calc.Money.bd;

/** Invented demo data for tests. These are NOT real figures of the user. */
final class DemoData {

    private DemoData() {
    }

    /** Demo salary: 6000 per month, no 13th salary. */
    static Salary salary() {
        return new Salary(bd(6000), false, bd("0.053"), bd("0.011"), bd("0.002425"), bd(250));
    }

    /** Demo tax table: yearly NET income step -> tax per year (CHF 2500 steps, 40000 to 75000). */
    static TaxTable taxTable() {
        long[][] rows = {
                {40000, 2621}, {42500, 2944}, {45000, 3341}, {47500, 3784}, {50000, 4208}, {52500, 4664},
                {55000, 5127}, {57500, 5610}, {60000, 6074}, {62500, 6537}, {65000, 7020}, {67500, 7483},
                {70000, 7973}, {72500, 8444}, {75000, 8993}};
        List<TaxRow> list = new java.util.ArrayList<>();
        for (long[] r : rows) {
            list.add(new TaxRow(bd(r[0]), bd(r[1])));
        }
        return new TaxTable(list);
    }

    static Params params() {
        return new Params(bd(2), bd(5), bd("0.2"));
    }

    /** Groups: Fixkosten 1855, Leben 603.33, Weiteres 20 (+ one inactive item) = 2478.33 per month. */
    static List<Group> groups() {
        Item rent = Item.fixed("Miete", "1400", Interval.MONTHLY, true);
        Item insurance = Item.fixed("Krankenkasse", "400", Interval.MONTHLY, true);
        Item contents = Item.fixed("Hausrat", "480", Interval.YEARLY, false);
        Item power = Item.fixed("Strom", "360", Interval.YEARLY, true).withKind(AmountKind.SHARED, 2);
        Item food = Item.fixed("Lebensmittel", "85", Interval.MONTHLY, true).withKind(AmountKind.PER_WEEK, 1);
        Item dining = Item.fixed("Essen auswaerts", "20", Interval.MONTHLY, false).withKind(AmountKind.PER_WORKDAY, 1);
        Item subscription = Item.fixed("Abo", "60", Interval.QUARTERLY, false);
        Item unused = Item.fixed("Nicht aktiv", "999", Interval.MONTHLY, false).inactive();
        return List.of(
                new Group("Fixkosten", true, List.of(rent, insurance, contents, power)),
                new Group("Leben", true, List.of(food, dining)),
                new Group("Weiteres", true, List.of(subscription, unused)));
    }

    /** 3a: 1260 per year. Split 50 / 25 / 25. Emergency fund: 6 months of essentials. */
    static SavingsPlan plan(String emergencyBalance) {
        return new SavingsPlan(bd(1260), 6, bd(emergencyBalance), List.of(
                new SavingsTarget("Notfallkonto", bd("0.5"), true),
                new SavingsTarget("Anlage Fonds", bd("0.25"), false),
                new SavingsTarget("Sparkonto", bd("0.25"), false)));
    }
}
