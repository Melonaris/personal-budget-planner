package ch.personalbudget.calc;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * A budget amount written as a formula, for example {@code 200 - abos}: numbers, {@code + - * /} and brackets, and
 * variables for groups, positions and the income.
 *
 * <p>A formula is kept in two forms. The <b>typed</b> form is what the user sees, with variables
 * ({@code 200 - abos}). The <b>stored</b> form names groups and positions by id ({@code 200 - {g12}}, a position is
 * {@code {i40}}), so renaming one changes nothing; the income variables are stored as they are. Spaces and brackets
 * are kept as typed in both forms.
 */
public final class Formula {

    /** What a variable stands for. */
    public sealed interface Ref permits GroupRef, ItemRef, IncomeRef {
    }

    /** A group: the sum of the monthly amounts of its positions. */
    public record GroupRef(long id) implements Ref {
    }

    /** A position: its own monthly amount. */
    public record ItemRef(long id) implements Ref {
    }

    /** One of {@link #INCOME}. */
    public record IncomeRef(String name) implements Ref {
    }

    public static final String BRUTTO = "brutto";
    public static final String NETTO = "netto";
    public static final String NETTO_NACH_STEUERN = "netto_nach_steuern";
    /** The income variables, monthly: gross, net (after social deductions and PK) and net after taxes. */
    public static final List<String> INCOME = List.of(BRUTTO, NETTO, NETTO_NACH_STEUERN);

    /** A formula that cannot be read; code is the error code for the API, detail an optional word for the message. */
    public static final class FormulaException extends RuntimeException {
        private final String code;
        private final String detail;

        public FormulaException(String code, String detail) {
            super(detail == null ? code : code + ": " + detail);
            this.code = code;
            this.detail = detail;
        }

        public String code() {
            return code;
        }

        public String detail() {
            return detail;
        }
    }

    /** A division by zero while calculating. */
    public static final class DivisionByZero extends RuntimeException {
        public DivisionByZero() {
            super("division by zero");
        }
    }

    public static final String SYNTAX = "FORMULA_SYNTAX";
    public static final String UNKNOWN_NAME = "FORMULA_UNKNOWN_NAME";
    public static final String DIVISION_BY_ZERO = "FORMULA_DIVISION_BY_ZERO";

    // ---- variables ----

    /**
     * The variable of a group or position name: lowercase, ä ö ü as ae oe ue, ß as ss, other accents dropped, and
     * every run of other characters as one {@code _}, none at the start or end. {@code Handy Abo} gives
     * {@code handy_abo}, {@code Auto / Benzin} gives {@code auto_benzin}.
     */
    public static String variable(String name) {
        String s = name.toLowerCase(Locale.ROOT)
                .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss");
        s = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        s = s.replaceAll("[^a-z0-9]+", "_");
        return s.replaceAll("^_+|_+$", "");
    }

    /** A name can only have a variable if it has a letter: a variable of digits alone would read as a number. */
    public static boolean hasLetter(String name) {
        return variable(name).chars().anyMatch(c -> c >= 'a' && c <= 'z');
    }

    /** brutto, netto and netto_nach_steuern belong to the income. */
    public static boolean reserved(String name) {
        return INCOME.contains(variable(name));
    }

    // ---- reading ----

    private enum Type { NUMBER, WORD, REF, PLUS, MINUS, TIMES, DIVIDE, OPEN, CLOSE, END }

    /** One piece of the text: start and end are its place in the text, ref is set for WORD and REF. */
    private record Token(Type type, int start, int end, String text, Ref ref) {
    }

    private sealed interface Node permits Num, Var, Neg, Bin {
    }

    private record Num(BigDecimal value) implements Node {
    }

    private record Var(Ref ref) implements Node {
    }

    private record Neg(Node inner) implements Node {
    }

    private record Bin(Type op, Node left, Node right) implements Node {
    }

    private final String text;
    private final List<Token> tokens;
    private final Node root;

    private Formula(String text, List<Token> tokens) {
        this.text = text;
        this.tokens = tokens;
        this.root = new Parser(tokens).parse();
    }

    /**
     * Reads what the user typed. lookup gives the group or position of a variable (the typed word is turned into a
     * variable first, so {@code Handy_Abo} finds {@code handy_abo}), or null if there is none; the income variables
     * need no lookup.
     *
     * @throws FormulaException with {@link #SYNTAX} or {@link #UNKNOWN_NAME}
     */
    public static Formula typed(String text, Function<String, Ref> lookup) {
        List<Token> tokens = tokenize(text, false);
        List<Token> resolved = new ArrayList<>();
        for (Token t : tokens) {
            if (t.type() != Type.WORD) {
                resolved.add(t);
                continue;
            }
            String v = variable(t.text());
            Ref ref = INCOME.contains(v) ? new IncomeRef(v) : lookup.apply(v);
            if (ref == null) {
                throw new FormulaException(UNKNOWN_NAME, t.text());
            }
            resolved.add(new Token(t.type(), t.start(), t.end(), t.text(), ref));
        }
        return new Formula(text, resolved);
    }

    /** Reads a formula in its stored form. */
    public static Formula stored(String stored) {
        return new Formula(stored, tokenize(stored, true));
    }

    /** A plain number (digits with an optional decimal point), which is an amount and not a formula. */
    public static boolean isNumber(String text) {
        return text.strip().matches("\\d+(\\.\\d+)?");
    }

    private static List<Token> tokenize(String text, boolean stored) {
        List<Token> out = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            Type op = switch (c) {
                case '+' -> Type.PLUS;
                case '-', '−' -> Type.MINUS;
                case '*', '×' -> Type.TIMES;
                case '/', '÷' -> Type.DIVIDE;
                case '(' -> Type.OPEN;
                case ')' -> Type.CLOSE;
                default -> null;
            };
            if (op != null) {
                out.add(new Token(op, i, i + 1, String.valueOf(c), null));
                i++;
            } else if (c == '{' && stored) {
                int end = text.indexOf('}', i);
                if (end < 0) {
                    throw new IllegalArgumentException("broken stored formula: " + text);
                }
                out.add(new Token(Type.REF, i, end + 1, text.substring(i, end + 1), parseRef(text.substring(i + 1, end))));
                i = end + 1;
            } else if (wordChar(c) || c == '.') {
                int start = i;
                while (i < text.length() && (wordChar(text.charAt(i)) || text.charAt(i) == '.')) {
                    i++;
                }
                String word = text.substring(start, i);
                if (word.matches("[0-9.]+")) {
                    if (!word.matches("\\d+(\\.\\d+)?|\\.\\d+")) {
                        throw new FormulaException(SYNTAX, word);
                    }
                    out.add(new Token(Type.NUMBER, start, i, word, null));
                } else if (word.contains(".")) {
                    throw new FormulaException(SYNTAX, word);
                } else if (stored) {
                    if (!INCOME.contains(word)) {
                        throw new IllegalArgumentException("unknown word in stored formula: " + text);
                    }
                    out.add(new Token(Type.WORD, start, i, word, new IncomeRef(word)));
                } else {
                    out.add(new Token(Type.WORD, start, i, word, null));
                }
            } else {
                throw new FormulaException(SYNTAX, String.valueOf(c));
            }
        }
        if (out.isEmpty()) {
            throw new FormulaException(SYNTAX, null);
        }
        return out;
    }

    private static boolean wordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private static Ref parseRef(String inside) {
        if (inside.matches("g\\d+")) {
            return new GroupRef(Long.parseLong(inside.substring(1)));
        }
        if (inside.matches("i\\d+")) {
            return new ItemRef(Long.parseLong(inside.substring(1)));
        }
        throw new IllegalArgumentException("broken reference {" + inside + "}");
    }

    private static String refText(Ref ref) {
        return switch (ref) {
            case GroupRef g -> "{g" + g.id() + "}";
            case ItemRef it -> "{i" + it.id() + "}";
            case IncomeRef in -> in.name();
        };
    }

    /** Recursive descent: expr = term (+|- term)*, term = factor (*|/ factor)*, factor = -factor | number | var | (expr). */
    private static final class Parser {
        private final List<Token> tokens;
        private int pos;

        Parser(List<Token> tokens) {
            this.tokens = tokens;
        }

        Node parse() {
            Node n = expr();
            if (pos < tokens.size()) {
                throw new FormulaException(SYNTAX, tokens.get(pos).text());
            }
            return n;
        }

        private Type peek() {
            return pos < tokens.size() ? tokens.get(pos).type() : Type.END;
        }

        private Node expr() {
            Node n = term();
            while (peek() == Type.PLUS || peek() == Type.MINUS) {
                Type op = tokens.get(pos++).type();
                n = new Bin(op, n, term());
            }
            return n;
        }

        private Node term() {
            Node n = factor();
            while (peek() == Type.TIMES || peek() == Type.DIVIDE) {
                Type op = tokens.get(pos++).type();
                n = new Bin(op, n, factor());
            }
            return n;
        }

        private Node factor() {
            Type t = peek();
            if (t == Type.END) {
                throw new FormulaException(SYNTAX, null);
            }
            Token token = tokens.get(pos++);
            return switch (t) {
                case MINUS -> new Neg(factor());
                case PLUS -> factor();
                case NUMBER -> new Num(new BigDecimal(token.text().startsWith(".") ? "0" + token.text() : token.text()));
                case WORD, REF -> new Var(token.ref());
                case OPEN -> {
                    Node inner = expr();
                    if (peek() != Type.CLOSE) {
                        throw new FormulaException(SYNTAX, peek() == Type.END ? ")" : tokens.get(pos).text());
                    }
                    pos++;
                    yield inner;
                }
                default -> throw new FormulaException(SYNTAX, token.text());
            };
        }
    }

    // ---- writing ----

    /** The stored form: groups and positions by id. */
    public String stored() {
        return replaceRefs(Formula::refText);
    }

    /** The typed form with today's variables; nameOf gives the variable of a group or position. */
    public String show(Function<Ref, String> nameOf) {
        return replaceRefs(ref -> ref instanceof IncomeRef in ? in.name() : nameOf.apply(ref));
    }

    /** The same formula with other groups and positions, for a copied budget. Ids missing from the maps stay. */
    public Formula remap(Map<Long, Long> groups, Map<Long, Long> items) {
        return stored(replaceRefs(ref -> refText(switch (ref) {
            case GroupRef g -> new GroupRef(groups.getOrDefault(g.id(), g.id()));
            case ItemRef it -> new ItemRef(items.getOrDefault(it.id(), it.id()));
            case IncomeRef in -> in;
        })));
    }

    private String replaceRefs(Function<Ref, String> write) {
        StringBuilder out = new StringBuilder();
        int last = 0;
        for (Token t : tokens) {
            if (t.ref() != null) {
                out.append(text, last, t.start()).append(write.apply(t.ref()));
                last = t.end();
            }
        }
        return out.append(text.substring(last)).toString().strip();
    }

    /** Every group, position and income the formula uses, in the order they appear. */
    public Set<Ref> refs() {
        Set<Ref> refs = new LinkedHashSet<>();
        for (Token t : tokens) {
            if (t.ref() != null) {
                refs.add(t.ref());
            }
        }
        return refs;
    }

    // ---- calculating ----

    /**
     * The result with the given values of the variables.
     *
     * @throws DivisionByZero if a divisor is 0
     */
    public BigDecimal evaluate(Function<Ref, BigDecimal> value) {
        return eval(root, value);
    }

    private static BigDecimal eval(Node n, Function<Ref, BigDecimal> value) {
        return switch (n) {
            case Num num -> num.value();
            case Var v -> value.apply(v.ref());
            case Neg neg -> eval(neg.inner(), value).negate();
            case Bin b -> {
                BigDecimal l = eval(b.left(), value);
                BigDecimal r = eval(b.right(), value);
                yield switch (b.op()) {
                    case PLUS -> l.add(r);
                    case MINUS -> l.subtract(r);
                    case TIMES -> l.multiply(r, Money.MC);
                    case DIVIDE -> {
                        if (r.signum() == 0) {
                            throw new DivisionByZero();
                        }
                        yield l.divide(r, Money.MC);
                    }
                    default -> throw new IllegalStateException(b.op().name());
                };
            }
        };
    }

    /** True if a divisor without variables is 0, such as {@code / 0} or {@code / (2 - 2)}: always a division by zero. */
    public boolean dividesByZero() {
        return dividesByZero(root);
    }

    private static boolean dividesByZero(Node n) {
        return switch (n) {
            case Num num -> false;
            case Var v -> false;
            case Neg neg -> dividesByZero(neg.inner());
            case Bin b -> dividesByZero(b.left()) || dividesByZero(b.right())
                    || b.op() == Type.DIVIDE && constant(b.right()) && isZero(b.right());
        };
    }

    private static boolean constant(Node n) {
        return switch (n) {
            case Num num -> true;
            case Var v -> false;
            case Neg neg -> constant(neg.inner());
            case Bin b -> constant(b.left()) && constant(b.right());
        };
    }

    private static boolean isZero(Node n) {
        try {
            return eval(n, ref -> BigDecimal.ZERO).signum() == 0;
        } catch (DivisionByZero e) {
            return false; // reported by the division inside it
        }
    }

    @Override
    public String toString() {
        return stored();
    }
}
