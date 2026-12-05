package ch.personalbudget.calc;

import ch.personalbudget.calc.SavingsAllocator.Entry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static ch.personalbudget.calc.Money.bd;
import static org.assertj.core.api.Assertions.assertThat;

class SavingsAllocatorTest {

    private static void is(BigDecimal actual, String expected) {
        assertThat(actual).isEqualByComparingTo(expected);
    }

    @Test
    void percentEntriesShareTheRest() {
        var r = SavingsAllocator.allocate(bd("1000"), List.of(
                Entry.percent("A", bd("0.5"), null), Entry.percent("B", bd("0.25"), null), Entry.percent("C", bd("0.25"), null)));
        is(r.amounts().get("A"), "500");
        is(r.amounts().get("B"), "250");
        is(r.unallocated(), "0");
    }

    @Test
    void fixedEntriesAreServedFirstAndOnlyUpToWhatIsLeft() {
        var r = SavingsAllocator.allocate(bd("700"), List.of(
                Entry.percent("P", bd("1"), null), Entry.fixed("F1", bd("500"), null), Entry.fixed("F2", bd("500"), null)));
        is(r.amounts().get("F1"), "500");
        is(r.amounts().get("F2"), "200");
        is(r.amounts().get("P"), "0");
    }

    @Test
    void limitedEntryIsCappedAndTheRestGoesToTheOthersInProportion() {
        var r = SavingsAllocator.allocate(bd("1000"), List.of(
                Entry.percent("A", bd("0.5"), bd("100")), Entry.percent("B", bd("0.25"), null), Entry.percent("C", bd("0.25"), null)));
        is(r.amounts().get("A"), "100");
        is(r.amounts().get("B"), "450");
        is(r.amounts().get("C"), "450");
    }

    @Test
    void reachedLimitDeactivatesTheEntry() {
        var r = SavingsAllocator.allocate(bd("600"), List.of(
                Entry.percent("A", bd("0.5"), BigDecimal.ZERO), Entry.percent("B", bd("0.5"), null)));
        is(r.amounts().get("A"), "0");
        is(r.amounts().get("B"), "600");
    }

    @Test
    void freedMoneyNeverGoesToAFixedEntry() {
        var r = SavingsAllocator.allocate(bd("1000"), List.of(
                Entry.fixed("F", bd("200"), null), Entry.percent("A", bd("0.5"), BigDecimal.ZERO), Entry.percent("B", bd("0.5"), null)));
        is(r.amounts().get("F"), "200");
        is(r.amounts().get("B"), "800");
    }

    @Test
    void fixedEntryWithLimitStopsAtTheLimit() {
        var r = SavingsAllocator.allocate(bd("1000"), List.of(
                Entry.fixed("F", bd("300"), bd("120")), Entry.percent("A", bd("1"), null)));
        is(r.amounts().get("F"), "120");
        is(r.amounts().get("A"), "880");
    }

    @Test
    void moneyStaysUnallocatedWhenEveryPercentEntryIsFull() {
        var r = SavingsAllocator.allocate(bd("1000"), List.of(
                Entry.percent("A", bd("0.5"), bd("100")), Entry.percent("B", bd("0.5"), bd("200"))));
        is(r.amounts().get("A"), "100");
        is(r.amounts().get("B"), "200");
        is(r.unallocated(), "700");
    }

    @Test
    void nothingIsAllocatedFromNegativeAmounts() {
        var r = SavingsAllocator.allocate(bd("-50"), List.of(Entry.percent("A", bd("1"), null)));
        is(r.amounts().get("A"), "0");
    }
}
