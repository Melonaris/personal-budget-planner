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
 * <p>
 * Every amount is in whole Rappen. PERCENT entries are rounded down, except one, the rounding sink, which gets
 * what is left, so the amounts add up exactly. The sink is the flagged entry; if it cannot be used, the first
 * open entry without a limit, else the first open one.
 */
public final class SavingsAllocator {

    public enum Kind { FIXED, PERCENT }

    /** room = how much more the entry may receive (limit - balance, at least 0); null = no limit. */
    public record Entry(String name, Kind kind, BigDecimal amount, BigDecimal share, BigDecimal room,
                        boolean sink) {
        public static Entry fixed(String name, BigDecimal amount, BigDecimal room) {
            return new Entry(name, Kind.FIXED, amount, BigDecimal.ZERO, room, false);
        }

        public static Entry percent(String name, BigDecimal share, BigDecimal room) {
            return new Entry(name, Kind.PERCENT, BigDecimal.ZERO, share, room, false);
        }

        public Entry asSink() {
            return new Entry(name, kind, amount, share, room, true);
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
        BigDecimal left = Money.floorTo(available.max(BigDecimal.ZERO), Money.RAPPEN);

        for (Entry e : entries) {
            if (e.kind() != Kind.FIXED) {
                continue;
            }
            BigDecimal give = left.min(e.amount()).max(BigDecimal.ZERO);
            if (e.room() != null) {
                give = give.min(e.room().max(BigDecimal.ZERO));
            }
            give = Money.floorTo(give, Money.RAPPEN);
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
                    BigDecimal room = Money.floorTo(e.room(), Money.RAPPEN);
                    out.put(e.name(), room);
                    left = left.subtract(room);
                    open.remove(e);
                    again = true;
                    break;
                }
            }
            if (!again) {
                Entry sink = sinkOf(open);
                BigDecimal rest = left;
                for (Entry e : open) {
                    if (e == sink) {
                        continue;
                    }
                    BigDecimal want = left.multiply(e.share()).divide(totalShare, 12, java.math.RoundingMode.HALF_EVEN);
                    BigDecimal give = Money.floorTo(want, Money.RAPPEN);
                    out.put(e.name(), give);
                    rest = rest.subtract(give);
                }
                BigDecimal give = sink.room() == null ? rest : rest.min(Money.floorTo(sink.room(), Money.RAPPEN));
                out.put(sink.name(), give);
                left = rest.subtract(give);
            }
        }
        return new Allocation(out, left);
    }

    /** Only entries with a share can take the rest; the caller makes sure there is at least one. */
    private static Entry sinkOf(List<Entry> open) {
        List<Entry> possible = open.stream().filter(e -> e.share().signum() > 0).toList();
        return possible.stream().filter(e -> e.sink() && e.room() == null).findFirst()
                .or(() -> possible.stream().filter(e -> e.room() == null).findFirst())
                .orElse(possible.get(0));
    }
}
