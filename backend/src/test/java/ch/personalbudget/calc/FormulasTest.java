package ch.personalbudget.calc;

import ch.personalbudget.calc.Formula.GroupRef;
import ch.personalbudget.calc.Formula.ItemRef;
import ch.personalbudget.calc.Formula.Ref;
import ch.personalbudget.calc.Formulas.Block;
import ch.personalbudget.calc.Formulas.Income;
import ch.personalbudget.calc.Formulas.Position;
import ch.personalbudget.calc.Formulas.Resolved;
import ch.personalbudget.calc.Model.AmountKind;
import ch.personalbudget.calc.Model.Interval;
import ch.personalbudget.calc.Model.Item;
import ch.personalbudget.calc.Model.Params;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static ch.personalbudget.calc.Money.bd;
import static org.assertj.core.api.Assertions.assertThat;

/** The formulas of a whole budget: values of the variables, circles and what counts as 0. */
class FormulasTest {

    private static final Params PARAMS = new Params(bd(0), bd(5), bd("0.2"));
    private static final Income INCOME = new Income(bd(8000), bd(7000), bd(6000));

    /** Builds a budget; variables are the names of the groups and positions. */
    private static final class Budget {
        final List<Block> blocks = new ArrayList<>();
        final Map<String, Ref> names = new HashMap<>();
        private long next = 1;
        private List<Position> open;

        Budget group(String name, boolean active) {
            open = new ArrayList<>();
            long id = next++;
            blocks.add(new Block(id, name, active, false, open));
            names.put(Formula.variable(name), new GroupRef(id));
            return this;
        }

        Budget savings() {
            open = new ArrayList<>();
            blocks.add(new Block(next++, "Sparen", true, true, open));
            return this;
        }

        long item(String name, String amount, Interval interval, boolean active) {
            long id = next++;
            Item item = new Item(name, bd(amount), interval, AmountKind.FIXED, 1, active, false);
            open.add(new Position(id, item, null));
            names.put(Formula.variable(name), new ItemRef(id));
            return id;
        }

        long item(String name, String amount) {
            return item(name, amount, Interval.MONTHLY, true);
        }

        long formula(String name, String typed, int sharedBy, boolean active) {
            long id = next++;
            names.put(Formula.variable(name), new ItemRef(id));
            Formula f = Formula.typed(typed, v -> names.get(v));
            Item item = new Item(name, BigDecimal.ZERO, Interval.MONTHLY,
                    sharedBy > 1 ? AmountKind.SHARED : AmountKind.FIXED, sharedBy, active, false);
            open.add(new Position(id, item, f));
            return id;
        }

        long formula(String name, String typed) {
            return formula(name, typed, 1, true);
        }

        Resolved resolve(Income income) {
            return Formulas.resolve(blocks, income, PARAMS);
        }

        Resolved resolve() {
            return resolve(INCOME);
        }
    }

    @Test
    void positionsAreMonthlyAndGroupsAreTheirSum() {
        Budget b = new Budget();
        b.group("Abos", true);
        b.item("Netflix", "20");
        b.item("Zeitung", "120", Interval.YEARLY, true);   // counts 10 a month
        b.item("Alt", "99", Interval.MONTHLY, false);       // switched off: 0
        b.group("Freizeit", true);
        long rest = b.formula("Rest", "200 - abos");
        long half = b.formula("Halb", "netflix / 2 + zeitung");

        Resolved r = b.resolve();

        assertThat(r.results().get(rest)).isEqualByComparingTo("170");
        assertThat(r.results().get(half)).isEqualByComparingTo("20");
        assertThat(r.problems()).isEmpty();
        Item resolvedRest = r.groups().get(1).items().get(0);
        assertThat(resolvedRest.amount()).isEqualByComparingTo("170");
        assertThat(resolvedRest.interval()).isEqualTo(Interval.MONTHLY);
    }

    @Test
    void anInactiveGroupCountsZero() {
        Budget b = new Budget();
        b.group("Ferien", false);
        b.item("Flug", "300");
        b.group("Andere", true);
        long f = b.formula("Rest", "500 - ferien - flug");

        assertThat(b.resolve().results().get(f)).isEqualByComparingTo("500");
    }

    @Test
    void formulasCanUseFormulasAndIncome() {
        Budget b = new Budget();
        b.group("Wohnen", true);
        long rent = b.formula("Miete", "netto_nach_steuern * 0.25");
        b.group("Rest", true);
        long rest = b.formula("Puffer", "wohnen / 10 + brutto - netto");

        Resolved r = b.resolve();
        assertThat(r.results().get(rent)).isEqualByComparingTo("1500");
        assertThat(r.results().get(rest)).isEqualByComparingTo("1150");
    }

    @Test
    void sharedByAppliesToTheMonthlyResult() {
        Budget b = new Budget();
        b.group("Wohnen", true);
        long rent = b.formula("Miete", "2000 + 1", 2, true);
        b.group("Andere", true);
        long check = b.formula("Kontrolle", "miete");

        Resolved r = b.resolve();
        assertThat(r.results().get(rent)).isEqualByComparingTo("2001");
        // the variable is the monthly amount as the list shows it: halved, rounded up to the Rappen
        assertThat(r.results().get(check)).isEqualByComparingTo("1000.50");
    }

    @Test
    void aNegativeResultCountsZeroWithAWarning() {
        Budget b = new Budget();
        b.group("Abos", true);
        b.item("Netflix", "250");
        long rest = b.formula("Rest", "200 - netflix");

        Resolved r = b.resolve();
        assertThat(r.results().get(rest)).isEqualByComparingTo("0");
        assertThat(r.problems()).containsEntry(rest, Formulas.NEGATIVE);
    }

    @Test
    void aDivisionByZeroCountsZeroWithAWarning() {
        Budget b = new Budget();
        b.group("Abos", true);
        b.item("Netflix", "0");
        long share = b.formula("Anteil", "100 / netflix");

        Resolved r = b.resolve();
        assertThat(r.results().get(share)).isEqualByComparingTo("0");
        assertThat(r.problems()).containsEntry(share, Formulas.DIVISION_BY_ZERO);
    }

    @Test
    void withoutTaxNettoNachSteuernCountsZeroWithAWarning() {
        Budget b = new Budget();
        b.group("Wohnen", true);
        long rent = b.formula("Miete", "netto_nach_steuern / 4");
        long other = b.formula("Strom", "netto / 100");

        Resolved r = b.resolve(new Income(bd(8000), bd(7000), null));
        assertThat(r.results().get(rent)).isEqualByComparingTo("0");
        assertThat(r.problems()).containsEntry(rent, Formulas.NO_TAX).doesNotContainKey(other);
        assertThat(r.results().get(other)).isEqualByComparingTo("70");
    }

    @Test
    void aPositionThatUsesItsOwnGroupIsACircle() {
        Budget b = new Budget();
        b.group("Abos", true);
        b.item("Netflix", "20");
        long handy = b.formula("Handy", "abos * 0.1");

        var links = Formulas.links(b.blocks);
        assertThat(Formulas.circle(links, new ItemRef(handy)))
                .containsExactly(new ItemRef(handy), b.names.get("abos"), new ItemRef(handy));
    }

    @Test
    void longerCirclesAreFoundAndNoCircleIsNull() {
        Budget b = new Budget();
        b.group("A", true);
        long x = b.formula("X", "10");
        b.group("B", true);
        long y = b.formula("Y", "a + 1");
        b.group("C", true);
        long z = b.formula("Z", "b * 2");

        var links = Formulas.links(b.blocks);
        assertThat(Formulas.circle(links, new ItemRef(z))).isNull();

        // X now uses C: x -> c -> z -> b -> y -> a -> x
        List<Position> groupA = b.blocks.get(0).positions();
        Position old = groupA.get(0);
        groupA.set(0, new Position(x, old.item(), Formula.typed("c", v -> b.names.get(v))));
        links = Formulas.links(b.blocks);
        assertThat(Formulas.circle(links, new ItemRef(x))).containsExactly(new ItemRef(x), b.names.get("c"),
                new ItemRef(z), b.names.get("b"), new ItemRef(y), b.names.get("a"), new ItemRef(x));
    }

    @Test
    void theCalculationTreatsACircleAsZeroAndDoesNotFail() {
        Budget b = new Budget();
        b.group("Abos", true);
        b.item("Netflix", "20");
        long handy = b.formula("Handy", "abos * 0.1");
        b.group("Andere", true);
        long other = b.formula("Andere Kosten", "netflix + 5");

        Resolved r = b.resolve();
        assertThat(r.problems()).containsEntry(handy, Formulas.CIRCLE).doesNotContainKey(other);
        assertThat(r.results().get(handy)).isEqualByComparingTo("0");
        assertThat(r.results().get(other)).isEqualByComparingTo("25");
    }

    @Test
    void sparenHasNoVariables() {
        Budget b = new Budget();
        b.savings();
        b.item("Konto", "100");
        b.group("Abos", true);
        Formula f = Formula.stored("{i2} + 1");   // id 2 is the Sparen position: no variable
        b.blocks.get(1).positions().add(new Position(9, new Item("X", BigDecimal.ZERO, Interval.MONTHLY,
                AmountKind.FIXED, 1, true, false), f));

        Resolved r = b.resolve();
        assertThat(r.problems()).containsEntry(9L, Formulas.BROKEN);
        assertThat(Formulas.links(b.blocks)).doesNotContainKey(new GroupRef(1));
    }
}
