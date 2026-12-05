package ch.personalbudget.calc;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Splits what is left of the surplus over the secondary savings entries.
 * <ol>
 *   <li>FIXED entries come first, in the given order: each gets up to its monthly amount, never more than is left.</li>
 *   <li>PERCENT entries share the rest by their percentages.</li>
 * </ol>
 * An entry can have a limit (room = limit - balance). When the room is used up the entry gets nothing; money that
 * does not fit goes to the other PERCENT entries in proportion to their shares (the "pot"). A FIXED entry never
 * gets more than its amount, so freed money is never given to it.
 */
public final class SavingsAllocator {

    public enum Kind { FIXED, PERCENT }

    /** room = how much more the entry may receive (limit - balance, at least 0); null = no limit. */
    public record Entry(String name, Kind kind, BigDecimal amount, BigDecimal share, BigDecimal room) {
        public static Entry fixed(String name, BigDecimal amount, BigDecimal room) {
            return new Entry(name, Kind.FIXED, amount, BigDecimal.ZERO, room);
        }

        public static Entry percent(String name, BigDecimal share, BigDecimal room) {
            return new Entry(name, Kind.PERCENT, BigDecimal.ZERO, share, room);
        }
    }

    public record Allocation(Map<String, BigDecimal> amounts, BigDecimal unallocated) {
    }

    private SavingsAllocator() {
    }

    public static Allocation allocate(BigDecimal available, List<Entry> entries) {
        Map<String, BigDecimal> out = new LinkedHashMap<>();
        for (Entry e : entries) {
            out.put(e.name(), BigDecimal.ZERO);
        }
        BigDecimal left = available.signum() < 0 ? BigDecimal.ZERO : available;

        for (Entry e : entries) {
            if (e.kind() != Kind.FIXED) {
                continue;
            }
            BigDecimal give = left.min(e.amount()).max(BigDecimal.ZERO);
            if (e.room() != null) {
                give = give.min(e.room().max(BigDecimal.ZERO));
            }
            out.put(e.name(), give);
            left = left.subtract(give);
        }

        List<Entry> open = new ArrayList<>();
        for (Entry e : entries) {
            if (e.kind() == Kind.PERCENT && (e.room() == null || e.room().signum() > 0)) {
                open.add(e);
            }
        }
        boolean again = true;
        while (again && !open.isEmpty()) {
            again = false;
            BigDecimal totalShare = open.stream().map(Entry::share).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (totalShare.signum() == 0) {
                break;
            }
            for (Entry e : open) {
                BigDecimal want = left.multiply(e.share()).divide(totalShare, 12, java.math.RoundingMode.HALF_EVEN);
                if (e.room() != null && want.compareTo(e.room()) > 0) {
                    out.put(e.name(), e.room());
                    left = left.subtract(e.room());
                    open.remove(e);
                    again = true;
                    break;
                }
            }
            if (!again) {
                for (Entry e : open) {
                    BigDecimal want = left.multiply(e.share()).divide(totalShare, 12, java.math.RoundingMode.HALF_EVEN);
                    out.put(e.name(), want);
                }
                BigDecimal given = open.stream().map(e -> out.get(e.name())).reduce(BigDecimal.ZERO, BigDecimal::add);
                left = left.subtract(given);
            }
        }
        if (left.abs().compareTo(new BigDecimal("0.000000001")) < 0) {
            left = BigDecimal.ZERO; // rounding dust of the divisions
        }
        return new Allocation(out, left);
    }
}
