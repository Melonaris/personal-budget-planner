package ch.personalbudget.calc;

import ch.personalbudget.calc.Formula.DivisionByZero;
import ch.personalbudget.calc.Formula.GroupRef;
import ch.personalbudget.calc.Formula.IncomeRef;
import ch.personalbudget.calc.Formula.ItemRef;
import ch.personalbudget.calc.Formula.Ref;
import ch.personalbudget.calc.Model.Group;
import ch.personalbudget.calc.Model.Interval;
import ch.personalbudget.calc.Model.Item;
import ch.personalbudget.calc.Model.Params;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The formulas of one budget: how its groups and positions depend on each other, and the amounts of the positions
 * whose amount is a formula.
 *
 * <p>A formula links to every variable it uses; a group links to all its positions (its variable is their sum).
 * The Sparen group and its positions have no variables.
 */
public final class Formulas {

    /** The result was below 0 and counts as 0. */
    public static final String NEGATIVE = "FORMULA_NEGATIVE";
    /** A divisor was 0: the position counts as 0. */
    public static final String DIVISION_BY_ZERO = Formula.DIVISION_BY_ZERO;
    /** The position is part of a circle: it counts as 0. */
    public static final String CIRCLE = "FORMULA_CIRCLE";
    /** The formula uses netto_nach_steuern while there is no tax yet: it counts as 0. */
    public static final String NO_TAX = "FORMULA_NO_TAX";
    /** The formula uses a group or position that does not exist (any more): it counts as 0. */
    public static final String BROKEN = "FORMULA_BROKEN";

    private Formulas() {
    }

    /** One position: formula is null when its amount is a plain number. */
    public record Position(long id, Item item, Formula formula) {
    }

    /** One group with its positions; savings = the Sparen group. */
    public record Block(long id, String name, boolean active, boolean savings, List<Position> positions) {
    }

    /** Monthly income; nettoNachSteuern is null while there is no tax. */
    public record Income(BigDecimal brutto, BigDecimal netto, BigDecimal nettoNachSteuern) {
    }

    /**
     * groups: the budget for the calculator, with every formula replaced by its monthly result. results: the result
     * of each formula (0 where it could not count), problems: what went wrong per position (codes above).
     */
    public record Resolved(List<Group> groups, Map<Long, BigDecimal> results, Map<Long, String> problems) {
    }

    // ---- links ----

    /** Who links to whom: a group to its positions, a formula to the groups and positions it uses. */
    public static Map<Ref, Set<Ref>> links(List<Block> blocks) {
        Map<Ref, Set<Ref>> links = new HashMap<>();
        for (Block b : blocks) {
            if (b.savings()) {
                continue;
            }
            Set<Ref> members = new LinkedHashSet<>();
            for (Position p : b.positions()) {
                members.add(new ItemRef(p.id()));
                if (p.formula() != null) {
                    Set<Ref> used = new LinkedHashSet<>();
                    p.formula().refs().stream().filter(r -> !(r instanceof IncomeRef)).forEach(used::add);
                    links.put(new ItemRef(p.id()), used);
                }
            }
            links.put(new GroupRef(b.id()), members);
        }
        return links;
    }

    /**
     * A circle that runs through start: the chain from start back to start (start first and last), or null if
     * there is none.
     */
    public static List<Ref> circle(Map<Ref, Set<Ref>> links, Ref start) {
        List<Ref> path = new ArrayList<>();
        path.add(start);
        return search(links, start, start, path, new HashSet<>()) ? path : null;
    }

    private static boolean search(Map<Ref, Set<Ref>> links, Ref at, Ref goal, List<Ref> path, Set<Ref> seen) {
        for (Ref next : links.getOrDefault(at, Set.of())) {
            if (next.equals(goal)) {
                path.add(next);
                return true;
            }
            if (seen.add(next)) {
                path.add(next);
                if (search(links, next, goal, path, seen)) {
                    return true;
                }
                path.removeLast();
            }
        }
        return false;
    }

    // ---- calculating ----

    /**
     * Works out every formula. A position caught in a circle counts 0 (the save refuses circles, this is the safety
     * net), so do a division by zero and a missing tax; a result below 0 counts as 0. Formulas are always monthly.
     */
    public static Resolved resolve(List<Block> blocks, Income income, Params params) {
        return new Resolver(blocks, income, params).run();
    }

    private static final class Resolver {
        private final List<Block> blocks;
        private final Income income;
        private final Params params;
        private final Map<Long, Position> positions = new HashMap<>();
        private final Map<Long, Block> blockOf = new HashMap<>();
        private final Map<Long, Block> groups = new HashMap<>();
        private final Map<Long, BigDecimal> results = new LinkedHashMap<>();
        private final Map<Long, String> problems = new LinkedHashMap<>();
        private final Map<Long, BigDecimal> monthly = new HashMap<>();

        Resolver(List<Block> blocks, Income income, Params params) {
            this.blocks = blocks;
            this.income = income;
            this.params = params;
            for (Block b : blocks) {
                groups.put(b.id(), b);
                for (Position p : b.positions()) {
                    positions.put(p.id(), p);
                    blockOf.put(p.id(), b);
                }
            }
        }

        Resolved run() {
            Map<Ref, Set<Ref>> links = links(blocks);
            // every circle runs through a formula: once those count 0, what is left has no circle
            for (Position p : positions.values()) {
                if (p.formula() != null && circle(links, new ItemRef(p.id())) != null) {
                    results.put(p.id(), BigDecimal.ZERO);
                    problems.put(p.id(), CIRCLE);
                }
            }
            List<Group> out = new ArrayList<>();
            for (Block b : blocks) {
                List<Item> items = new ArrayList<>();
                for (Position p : b.positions()) {
                    items.add(p.formula() == null ? p.item() : withAmount(p, result(p)));
                }
                out.add(new Group(b.name(), b.active(), items, b.savings()));
            }
            return new Resolved(out, results, problems);
        }

        private static Item withAmount(Position p, BigDecimal amount) {
            Item i = p.item();
            return new Item(i.name(), amount, Interval.MONTHLY, i.kind(), i.sharedBy(), i.active(), i.essential(),
                    i.slot(), i.free());
        }

        /** The result of a formula, worked out once. */
        private BigDecimal result(Position p) {
            BigDecimal known = results.get(p.id());
            if (known != null) {
                return known;
            }
            BigDecimal r;
            try {
                r = p.formula().evaluate(this::value);
                if (r.signum() < 0) {
                    problems.put(p.id(), NEGATIVE);
                    r = BigDecimal.ZERO;
                }
            } catch (DivisionByZero e) {
                problems.put(p.id(), DIVISION_BY_ZERO);
                r = BigDecimal.ZERO;
            } catch (Missing e) {
                problems.put(p.id(), e.code);
                r = BigDecimal.ZERO;
            }
            results.put(p.id(), r);
            return r;
        }

        private BigDecimal value(Ref ref) {
            return switch (ref) {
                case IncomeRef in -> switch (in.name()) {
                    case Formula.BRUTTO -> income.brutto();
                    case Formula.NETTO -> income.netto();
                    default -> {
                        if (income.nettoNachSteuern() == null) {
                            throw new Missing(NO_TAX);
                        }
                        yield income.nettoNachSteuern();
                    }
                };
                case ItemRef it -> {
                    Position p = positions.get(it.id());
                    if (p == null || blockOf.get(it.id()).savings()) {
                        throw new Missing(BROKEN);
                    }
                    yield monthly(p);
                }
                case GroupRef g -> {
                    Block b = groups.get(g.id());
                    if (b == null || b.savings()) {
                        throw new Missing(BROKEN);
                    }
                    BigDecimal sum = BigDecimal.ZERO;
                    for (Position p : b.positions()) {
                        sum = sum.add(monthly(p));
                    }
                    yield sum;
                }
            };
        }

        /** The monthly amount of a position as the list shows it; switched off (or in a group that is) counts 0. */
        private BigDecimal monthly(Position p) {
            if (!p.item().active() || !blockOf.get(p.id()).active()) {
                return BigDecimal.ZERO;
            }
            BigDecimal known = monthly.get(p.id());
            if (known != null) {
                return known;
            }
            Item item = p.formula() == null ? p.item() : withAmount(p, result(p));
            BigDecimal m = BudgetCalculator.monthlyAmount(item, params);
            monthly.put(p.id(), m);
            return m;
        }
    }

    /** A value that a formula needs is not there. */
    private static final class Missing extends RuntimeException {
        private final String code;

        Missing(String code) {
            super(code, null, false, false);
            this.code = code;
        }
    }
}
