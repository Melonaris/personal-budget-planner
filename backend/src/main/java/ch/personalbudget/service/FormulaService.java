package ch.personalbudget.service;

import ch.personalbudget.calc.Formula;
import ch.personalbudget.calc.Formula.FormulaException;
import ch.personalbudget.calc.Formula.GroupRef;
import ch.personalbudget.calc.Formula.ItemRef;
import ch.personalbudget.calc.Formula.Ref;
import ch.personalbudget.calc.Formulas;
import ch.personalbudget.calc.Formulas.Block;
import ch.personalbudget.calc.Formulas.Position;
import ch.personalbudget.data.Rows.GroupRow;
import ch.personalbudget.data.Rows.ItemRow;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.web.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Variables and formulas of a budget: which names are free, reading and checking a formula before it is saved,
 * showing it with today's variables, and which formulas use a group or position.
 */
@Service
public class FormulaService {

    /** Id of a position that is not saved yet, while its formula is checked. */
    private static final long NEW = -1;

    private final ScenarioRepo scenarios;

    public FormulaService(ScenarioRepo scenarios) {
        this.scenarios = scenarios;
    }

    /**
     * One budget read for its formulas. variables: variable to group or position; names: the other way round;
     * labels: the names as written. The Sparen group and its positions have no variables.
     */
    public record Budget(List<Block> blocks, List<ItemRow> rows, Map<String, Ref> variables, Map<Ref, String> names,
                         Map<Ref, String> labels) {

        /** The formula of a position with today's variables, or null for a plain amount. */
        public String show(ItemRow row) {
            return row.formula() == null ? null
                    : Formula.stored(row.formula()).show(r -> names.getOrDefault(r, "?"));
        }

        public ItemRow shown(ItemRow row) {
            return row.withFormula(show(row));
        }

        /** Every group and position variable, in the order of the page (groups before their positions). */
        public List<Variable> list() {
            List<Variable> out = new ArrayList<>();
            for (Block b : blocks) {
                if (b.savings()) {
                    continue;
                }
                out.add(new Variable(names.get(new GroupRef(b.id())), "GROUP", b.id(), b.id()));
                for (Position p : b.positions()) {
                    out.add(new Variable(names.get(new ItemRef(p.id())), "ITEM", p.id(), b.id()));
                }
            }
            return out;
        }
    }

    /** A variable for the formula field: type GROUP or ITEM, id of the group or position, groupId the group it is in. */
    public record Variable(String variable, String type, long id, long groupId) {
    }

    public Budget budget(long scenarioId) {
        List<Block> blocks = new ArrayList<>();
        List<ItemRow> rows = new ArrayList<>();
        Map<String, Ref> variables = new HashMap<>();
        Map<Ref, String> names = new HashMap<>();
        Map<Ref, String> labels = new HashMap<>();
        for (GroupRow g : scenarios.groups(scenarioId)) {
            boolean savings = "SAVINGS".equals(g.kind());
            List<Position> positions = new ArrayList<>();
            if (!savings) {
                add(new GroupRef(g.id()), g.name(), variables, names, labels);
            }
            for (ItemRow i : scenarios.items(g.id())) {
                rows.add(i);
                positions.add(new Position(i.id(), CalculationService.toItem(i),
                        i.formula() == null ? null : Formula.stored(i.formula())));
                if (!savings) {
                    add(new ItemRef(i.id()), i.name(), variables, names, labels);
                }
            }
            blocks.add(new Block(g.id(), g.name(), g.active(), savings, positions));
        }
        return new Budget(blocks, rows, variables, names, labels);
    }

    private static void add(Ref ref, String name, Map<String, Ref> variables, Map<Ref, String> names,
                            Map<Ref, String> labels) {
        String v = Formula.variable(name);
        variables.putIfAbsent(v, ref);
        names.put(ref, v);
        labels.put(ref, name);
    }

    // ---- names ----

    /**
     * A group or position name must give a variable of its own in the budget: with a letter, not one of the
     * income variables and not the variable of another group or position. self is the one being renamed, null
     * for a new one.
     */
    public void checkName(long scenarioId, String name, Ref self) {
        if (!Formula.hasLetter(name)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "NAME_NEEDS_LETTER", Map.of());
        }
        String variable = Formula.variable(name);
        if (Formula.reserved(name)) {
            throw new ApiError(HttpStatus.CONFLICT, "NAME_RESERVED", Map.of("variable", variable));
        }
        Budget b = budget(scenarioId);
        Ref other = b.variables().get(variable);
        if (other != null && !other.equals(self)) {
            throw new ApiError(HttpStatus.CONFLICT, "NAME_TAKEN",
                    Map.of("name", b.labels().get(other), "variable", variable));
        }
    }

    // ---- saving a formula ----

    /**
     * Reads and checks the formula of a position that is about to be saved and returns its stored form, or null
     * when typed is empty (a plain amount). Formulas are monthly only, only Fester or Geteilter Betrag, never in
     * Sparen; unknown names, a divisor of 0 and circles are refused.
     *
     * @param itemId the position, null for a new one
     * @param name   the name it is saved with
     */
    public String prepare(GroupRow group, Long itemId, String name, String typed, int timesPerYear, String kind) {
        if (typed == null || typed.isBlank()) {
            return null;
        }
        if ("SAVINGS".equals(group.kind())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "FORMULA_NOT_IN_SAVINGS", Map.of());
        }
        checkMonthly(timesPerYear, kind);
        Budget b = budget(group.scenarioId());
        ItemRef self = new ItemRef(itemId == null ? NEW : itemId);
        // the position answers to the name it is saved with
        Map<String, Ref> variables = new HashMap<>(b.variables());
        variables.values().remove(self);
        variables.putIfAbsent(Formula.variable(name), self);
        Formula formula;
        try {
            formula = Formula.typed(typed, variables::get);
        } catch (FormulaException e) {
            throw new ApiError(HttpStatus.BAD_REQUEST, e.code(),
                    e.detail() == null ? Map.of() : Map.of("word", e.detail()));
        }
        if (formula.dividesByZero()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, Formula.DIVISION_BY_ZERO, Map.of());
        }
        List<Ref> chain = Formulas.circle(Formulas.links(withPosition(b.blocks(), group.id(), self.id(), formula)), self);
        if (chain != null) {
            Map<Ref, String> names = new HashMap<>(b.names());
            names.put(self, Formula.variable(name));
            throw new ApiError(HttpStatus.BAD_REQUEST, "FORMULA_CIRCLE",
                    Map.of("chain", chain.stream().map(names::get).collect(Collectors.joining(" → "))));
        }
        return formula.stored();
    }

    /** A formula is always per month, and only a Fester or Geteilter Betrag. */
    public static void checkMonthly(int timesPerYear, String kind) {
        if (timesPerYear != 12) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "FORMULA_MONTHLY_ONLY", Map.of());
        }
        if (!"FIXED".equals(kind) && !"SHARED".equals(kind)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "FORMULA_KIND", Map.of());
        }
    }

    /** The budget with the position (new or changed) carrying the formula, in its group. */
    private static List<Block> withPosition(List<Block> blocks, long groupId, long itemId, Formula formula) {
        List<Block> out = new ArrayList<>();
        for (Block b : blocks) {
            List<Position> positions = new ArrayList<>(b.positions().stream().filter(p -> p.id() != itemId).toList());
            if (b.id() == groupId) {
                positions.add(new Position(itemId, null, formula));
            }
            out.add(new Block(b.id(), b.name(), b.active(), b.savings(), positions));
        }
        return out;
    }

    // ---- deleting ----

    /**
     * Refuses to delete what a formula uses, with the list of those formulas ("Rest: 200 - abos"). ignore: the
     * positions that go too (those of a deleted group), whose formulas do not count.
     */
    public void checkUnused(long scenarioId, Set<Ref> deleted, Set<Long> ignore) {
        Budget b = budget(scenarioId);
        List<String> users = new ArrayList<>();
        for (ItemRow row : b.rows()) {
            if (row.formula() == null || ignore.contains(row.id())) {
                continue;
            }
            if (Formula.stored(row.formula()).refs().stream().anyMatch(deleted::contains)) {
                users.add(row.name() + ": " + b.show(row));
            }
        }
        if (!users.isEmpty()) {
            throw new ApiError(HttpStatus.CONFLICT, "IN_USE_BY_FORMULA", Map.of("formulas", users));
        }
    }
}
