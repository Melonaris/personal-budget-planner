package ch.personalbudget.calc;

import ch.personalbudget.calc.WealthTaxTable.Row;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WealthTaxTableTest {

    private static BigDecimal bd(long v) {
        return BigDecimal.valueOf(v);
    }

    /** 20'000 and 40'000 are free, then the tax rises by 100 per step. */
    private final WealthTaxTable table = new WealthTaxTable(List.of(new Row(bd(20000), bd(0)),
            new Row(bd(40000), bd(0)), new Row(bd(60000), bd(100)), new Row(bd(80000), bd(200)),
            new Row(bd(100000), bd(300))));

    @Test
    void wealthZeroIsAlwaysZeroAndNegativeToo() {
        assertThat(table.lookup(bd(0))).isEqualTo(new WealthTaxTable.Lookup(BigDecimal.ZERO, false));
        assertThat(table.lookup(bd(-5)).tax()).isEqualByComparingTo("0");
    }

    @Test
    void theWealthIsRoundedUpToTheNextStep() {
        assertThat(table.lookup(bd(1)).tax()).isEqualByComparingTo("0");       // step 20'000
        assertThat(table.lookup(bd(40000)).tax()).isEqualByComparingTo("0");   // exactly on a step
        assertThat(table.lookup(bd(40001)).tax()).isEqualByComparingTo("100"); // next step 60'000
        assertThat(table.lookup(bd(79999)).tax()).isEqualByComparingTo("200");
    }

    @Test
    void aValueOfTheTableIsNotMarkedAsCalculated() {
        assertThat(table.lookup(bd(100000)).calculated()).isFalse();
    }

    @Test
    void aboveTheTableTheLastSlopeIsContinuedAndMarked() {
        var one = table.lookup(bd(100001));   // one step beyond
        assertThat(one.tax()).isEqualByComparingTo("400");
        assertThat(one.calculated()).isTrue();
        assertThat(table.lookup(bd(160000)).tax()).isEqualByComparingTo("600"); // three steps beyond
    }

    @Test
    void aTableOfOneRowHasNoSlopeAndStaysFlat() {
        var single = new WealthTaxTable(List.of(new Row(bd(20000), bd(5))));
        assertThat(single.lookup(bd(90000)).tax()).isEqualByComparingTo("5");
        assertThat(single.lookup(bd(90000)).calculated()).isTrue();
    }

    @Test
    void anEmptyOrUnsortedTableIsRefused() {
        assertThatThrownBy(() -> new WealthTaxTable(List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WealthTaxTable(List.of(new Row(bd(40000), bd(1)), new Row(bd(20000), bd(0)))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theHighestWealthIsTheLastStep() {
        assertThat(table.highest()).isEqualByComparingTo("100000");
    }
}
