package ch.personalbudget.calc;

import ch.personalbudget.calc.ShareTarget.Base;
import ch.personalbudget.calc.ShareTarget.Check;
import ch.personalbudget.calc.ShareTarget.Mode;
import ch.personalbudget.calc.ShareTarget.Status;
import org.junit.jupiter.api.Test;

import static ch.personalbudget.calc.Money.bd;
import static org.assertj.core.api.Assertions.assertThat;

class ShareTargetTest {

    private static Check check(String value, String base, int percent, Mode mode) {
        return ShareTarget.check(bd(value), bd(base), percent, Base.GROSS, mode);
    }

    @Test
    void atLeastIsMetFromTheTargetOnAndRoundsDown() {
        assertThat(check("2100", "10000", 20, Mode.AT_LEAST)).isEqualTo(new Check(Status.MET, 21));
        // exactly on target counts as met
        assertThat(check("2000", "10000", 20, Mode.AT_LEAST)).isEqualTo(new Check(Status.MET, 20));
        // 19.99 % is missed and reads 19, never 20
        assertThat(check("1999", "10000", 20, Mode.AT_LEAST)).isEqualTo(new Check(Status.MISSED, 19));
        // 20.99 % reads 20
        assertThat(check("2099", "10000", 20, Mode.AT_LEAST)).isEqualTo(new Check(Status.MET, 20));
    }

    @Test
    void atMostIsMetUpToTheTargetAndRoundsUp() {
        assertThat(check("2900", "10000", 30, Mode.AT_MOST)).isEqualTo(new Check(Status.MET, 29));
        // exactly on target counts as met
        assertThat(check("3000", "10000", 30, Mode.AT_MOST)).isEqualTo(new Check(Status.MET, 30));
        // 30.01 % is missed and reads 31, never 30
        assertThat(check("3001", "10000", 30, Mode.AT_MOST)).isEqualTo(new Check(Status.MISSED, 31));
        // 29.01 % reads 30
        assertThat(check("2901", "10000", 30, Mode.AT_MOST)).isEqualTo(new Check(Status.MET, 30));
    }

    @Test
    void theCheckComparesAmountsNotTheRoundedPercentage() {
        // a Rappen below the target is missed, although it is 19.9999 %
        assertThat(check("1999.99", "10000", 20, Mode.AT_LEAST).status()).isEqualTo(Status.MISSED);
        assertThat(check("3000.01", "10000", 30, Mode.AT_MOST).status()).isEqualTo(Status.MISSED);
    }

    @Test
    void aNegativeValueReadsAsANegativeShare() {
        assertThat(check("-500", "10000", 20, Mode.AT_LEAST)).isEqualTo(new Check(Status.MISSED, -5));
    }

    @Test
    void anUnknownValueOrBaseIsPending() {
        assertThat(ShareTarget.check(null, bd(1000), 20, Base.NET_AFTER_TAX, Mode.AT_LEAST))
                .isEqualTo(new Check(Status.PENDING, null));
        assertThat(ShareTarget.check(bd(100), null, 20, Base.NET_AFTER_TAX, Mode.AT_MOST))
                .isEqualTo(new Check(Status.PENDING, null));
    }

    @Test
    void aBaseOfZeroOrBelowHasNoPercentageButIsStillChecked() {
        // as the old savings check: a surplus below 20 % of a negative disposable income is missed
        assertThat(ShareTarget.check(bd(-300), bd(-100), 20, Base.NET_AFTER_TAX, Mode.AT_LEAST))
                .isEqualTo(new Check(Status.MISSED, null));
        assertThat(ShareTarget.check(bd(0), bd(0), 20, Base.NET, Mode.AT_LEAST))
                .isEqualTo(new Check(Status.MET, null));
        assertThat(ShareTarget.check(bd(10), bd(0), 20, Base.GROSS, Mode.AT_MOST))
                .isEqualTo(new Check(Status.MISSED, null));
    }

    @Test
    void withoutNecessaryPositionsANecessaryTargetIsNotChecked() {
        assertThat(ShareTarget.check(bd(500), bd(0), 20, Base.NECESSARY, Mode.AT_MOST))
                .isEqualTo(new Check(Status.UNCHECKED, null));
        assertThat(ShareTarget.check(bd(500), bd(2000), 20, Base.NECESSARY, Mode.AT_MOST))
                .isEqualTo(new Check(Status.MISSED, 25));
    }
}
