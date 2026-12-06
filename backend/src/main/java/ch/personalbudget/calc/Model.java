package ch.personalbudget.calc;

import java.math.BigDecimal;
import java.util.List;

/** Plain input types for the calculation engine. No framework, no database: easy to test. */
public final class Model {

    private Model() {
    }

    /** How often an item is paid per year. Monthly amount = amount * timesPerYear / 12. */
    public record Interval(int timesPerYear) {
        public static final Interval MONTHLY = new Interval(12);
        public static final Interval QUARTERLY = new Interval(4);
        public static final Interval YEARLY = new Interval(1);

        public Interval {
            if (timesPerYear <= 0) {
                throw new IllegalArgumentException("timesPerYear must be > 0");
            }
        }

        public static Interval timesPerYear(int n) {
            return new Interval(n);
        }
    }

    public enum AmountKind {
        /** Plain amount. */
        FIXED,
        /** Same as FIXED; sharedBy is applied to every kind. Kept for items saved before the split setting. */
        SHARED,
        /** Amount per week, converted to a month with 52/12. Interval is ignored. */
        PER_WEEK,
        /** Amount per working day: amount * (5 - homeoffice days) * ((52 - holiday weeks) / 12). Interval is ignored. */
        PER_WORKDAY
    }

    /** Place of a position in the Sparen group: primary is paid first, secondary gets what is left. */
    public enum Slot { PRIMARY, SECONDARY }

    /**
     * slot and free are only used in the Sparen group. free = Freiverfügbar (a saving that can be emptied any time,
     * not a cost); otherwise Gebunden (locked, e.g. Säule 3a, counted as a cost).
     */
    public record Item(String name, BigDecimal amount, Interval interval, AmountKind kind, int sharedBy,
                       boolean active, boolean essential, Slot slot, boolean free) {
        public Item {
            if (sharedBy < 1) {
                throw new IllegalArgumentException("sharedBy must be >= 1");
            }
        }

        public Item(String name, BigDecimal amount, Interval interval, AmountKind kind, int sharedBy,
                    boolean active, boolean essential) {
            this(name, amount, interval, kind, sharedBy, active, essential, null, false);
        }

        public static Item fixed(String name, String amount, Interval interval, boolean essential) {
            return new Item(name, Money.bd(amount), interval, AmountKind.FIXED, 1, true, essential);
        }

        public Item inactive() {
            return new Item(name, amount, interval, kind, sharedBy, false, essential, slot, free);
        }

        public Item withKind(AmountKind newKind, int newSharedBy) {
            return new Item(name, amount, interval, newKind, newSharedBy, active, essential, slot, free);
        }
    }

    /** savings: the Sparen group. Its free items are savings, its bound items are costs. */
    public record Group(String name, boolean active, List<Item> items, boolean savings) {
        public Group(String name, boolean active, List<Item> items) {
            this(name, active, items, false);
        }
    }

    /** Salary settings of one employer for one year. */
    public record Salary(BigDecimal baseGrossMonthly, boolean hasThirteenthSalary,
                         BigDecimal ahvRate, BigDecimal alvRate, BigDecimal nbuRate, BigDecimal pkMonthly,
                         BigDecimal monthlyBonus) {
        /** Without a monthly bonus. */
        public Salary(BigDecimal baseGrossMonthly, boolean hasThirteenthSalary,
                      BigDecimal ahvRate, BigDecimal alvRate, BigDecimal nbuRate, BigDecimal pkMonthly) {
            this(baseGrossMonthly, hasThirteenthSalary, ahvRate, alvRate, nbuRate, pkMonthly, BigDecimal.ZERO);
        }
    }

    public record TaxRow(BigDecimal income, BigDecimal tax) {
    }

    /** What a tax lookup returned. aboveTable is true if the income is higher than the last step. */
    public record TaxLookup(BigDecimal stepIncome, BigDecimal tax, boolean aboveTable) {
    }

    /** Tax table for one municipality, year and tax profile. Rows must be sorted by income ascending. */
    public record TaxTable(List<TaxRow> rows) {
        public TaxTable {
            if (rows.isEmpty()) {
                throw new IllegalArgumentException("tax table is empty");
            }
            for (int i = 1; i < rows.size(); i++) {
                if (rows.get(i).income().compareTo(rows.get(i - 1).income()) <= 0) {
                    throw new IllegalArgumentException("tax table must be sorted ascending by income");
                }
            }
        }

        /** The same table with a fixed amount added to every tax, e.g. the wealth tax of the year. */
        public TaxTable plus(BigDecimal extra) {
            if (extra.signum() == 0) {
                return this;
            }
            return new TaxTable(rows.stream().map(r -> new TaxRow(r.income(), r.tax().add(extra))).toList());
        }

        /**
         * Spreadsheet rule: INDEX(table, MIN(rows, COUNTIF(incomes, "<" & Y) + 1)).
         * The first step strictly above Y; an income exactly on a step uses that step.
         * Above the last step the last row is used and aboveTable is set.
         */
        public TaxLookup lookup(BigDecimal yearlyNet) {
            int smaller = 0;
            for (TaxRow row : rows) {
                if (row.income().compareTo(yearlyNet) < 0) {
                    smaller++;
                }
            }
            boolean above = smaller >= rows.size();
            int index = Math.min(rows.size(), smaller + 1) - 1;
            TaxRow row = rows.get(index);
            return new TaxLookup(row.income(), row.tax(), above);
        }
    }

    /** Scenario settings used by the amount kinds and the savings check. */
    public record Params(BigDecimal homeofficeDaysPerWeek, BigDecimal holidayWeeks, BigDecimal savingsThreshold) {
    }

    /**
     * One savings position. rule FIXED: up to the amount per month (amount per payment x times per year / 12), served first. PERCENT: share of the rest.
     * Limit: limitAmount (CHF) or limitMonths x (essential costs + pillar 3a); balance = what is saved so far.
     * Once balance has reached the limit the entry is full and gets nothing (it may pass the limit in the month it crosses it).
     */
    public record SavingsTarget(String name, BigDecimal share, boolean emergencyFund, Rule rule,
                                BigDecimal amount, int timesPerYear, BigDecimal limitAmount, Integer limitMonths,
                                BigDecimal balance, boolean roundingSink, boolean essential) {
        public SavingsTarget(String name, BigDecimal share, boolean emergencyFund, Rule rule, BigDecimal amount,
                             int timesPerYear, BigDecimal limitAmount, Integer limitMonths, BigDecimal balance,
                             boolean roundingSink) {
            this(name, share, emergencyFund, rule, amount, timesPerYear, limitAmount, limitMonths, balance,
                    roundingSink, false);
        }

        public SavingsTarget(String name, BigDecimal share, boolean emergencyFund, Rule rule, BigDecimal amount,
                             int timesPerYear, BigDecimal limitAmount, Integer limitMonths, BigDecimal balance) {
            this(name, share, emergencyFund, rule, amount, timesPerYear, limitAmount, limitMonths, balance, false);
        }

        public SavingsTarget withRoundingSink() {
            return new SavingsTarget(name, share, emergencyFund, rule, amount, timesPerYear, limitAmount,
                    limitMonths, balance, true, essential);
        }

        /** A notwendig position counts like an essential cost: "months of costs" limits and the emergency target include it. */
        public SavingsTarget withEssential(boolean value) {
            return new SavingsTarget(name, share, emergencyFund, rule, amount, timesPerYear, limitAmount,
                    limitMonths, balance, roundingSink, value);
        }

        /** The emergency fund is limited by its target. */
        public boolean limited() {
            return emergencyFund || limitAmount != null || limitMonths != null;
        }

        public SavingsTarget(String name, BigDecimal share, boolean emergencyFund) {
            this(name, share, emergencyFund, Rule.PERCENT, BigDecimal.ZERO, 12, null, null, BigDecimal.ZERO);
        }

        /** Amount per month as a monthly payment: amount x times per year / 12. */
        public SavingsTarget(String name, BigDecimal share, boolean emergencyFund, Rule rule, BigDecimal monthlyAmount,
                             BigDecimal limitAmount, Integer limitMonths, BigDecimal balance) {
            this(name, share, emergencyFund, rule, monthlyAmount, 12, limitAmount, limitMonths, balance);
        }

        /** What the position takes per month: amount x times per year / 12. */
        public BigDecimal monthly() {
            return amount.multiply(BigDecimal.valueOf(timesPerYear)).divide(BigDecimal.valueOf(12), 12, java.math.RoundingMode.HALF_EVEN);
        }
    }

    /**
     * PRIMARY: must-save positions (e.g. Säule 3a), paid in full before anything else, whatever the income.
     * FIXED / PERCENT: secondary positions that share what is left (fixed amounts first, then percentages).
     */
    public enum Rule { PRIMARY, FIXED, PERCENT }

    /** Shares of all targets must add up to 1 (100 %). */
    public record SavingsPlan(BigDecimal pillar3aYearly, int emergencyMonths, BigDecimal emergencyBalance,
                              List<SavingsTarget> targets) {
    }
}
