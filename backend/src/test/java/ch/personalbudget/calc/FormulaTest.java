package ch.personalbudget.calc;

import ch.personalbudget.calc.Formula.FormulaException;
import ch.personalbudget.calc.Formula.GroupRef;
import ch.personalbudget.calc.Formula.IncomeRef;
import ch.personalbudget.calc.Formula.ItemRef;
import ch.personalbudget.calc.Formula.Ref;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Variables from names, reading, storing and calculating one formula. */
class FormulaTest {

    /** abos is group 1, handy_abo position 7, miete position 8. */
    private static final Map<String, Ref> BUDGET = Map.of(
            "abos", new GroupRef(1), "handy_abo", new ItemRef(7), "miete", new ItemRef(8));
    private static final Function<String, Ref> LOOKUP = BUDGET::get;

    private static BigDecimal calc(String typed, Map<Ref, String> values) {
        return Formula.typed(typed, LOOKUP).evaluate(r -> new BigDecimal(values.getOrDefault(r, "0")));
    }

    @Test
    void variablesAreLowercaseWithUnderscores() {
        assertThat(Formula.variable("Handy Abo")).isEqualTo("handy_abo");
        assertThat(Formula.variable("handy_abo")).isEqualTo("handy_abo");
        assertThat(Formula.variable("  Auto / Benzin ")).isEqualTo("auto_benzin");
        assertThat(Formula.variable("Gebühren & Steuern")).isEqualTo("gebuehren_steuern");
        assertThat(Formula.variable("Größe")).isEqualTo("groesse");
        assertThat(Formula.variable("Café-Besuche")).isEqualTo("cafe_besuche");
        assertThat(Formula.variable("Säule 3a")).isEqualTo("saeule_3a");
        assertThat(Formula.variable("3a Konto")).isEqualTo("3a_konto");
        assertThat(Formula.variable("Kaffee ☕")).isEqualTo("kaffee");
    }

    @Test
    void aNameNeedsALetterAndIncomeNamesAreReserved() {
        assertThat(Formula.hasLetter("2024")).isFalse();
        assertThat(Formula.hasLetter("€ / %")).isFalse();
        assertThat(Formula.hasLetter("3a")).isTrue();
        assertThat(Formula.reserved("Netto")).isTrue();
        assertThat(Formula.reserved("Netto nach Steuern")).isTrue();
        assertThat(Formula.reserved("Brutto")).isTrue();
        assertThat(Formula.reserved("Netto Lohn")).isFalse();
    }

    @Test
    void operatorsFollowTheUsualOrderAndBrackets() {
        assertThat(calc("200 - 50 * 2", Map.of())).isEqualByComparingTo("100");
        assertThat(calc("(200 - 50) * 2", Map.of())).isEqualByComparingTo("300");
        assertThat(calc("100 / 4 / 5", Map.of())).isEqualByComparingTo("5");
        assertThat(calc("10 - 4 - 3", Map.of())).isEqualByComparingTo("3");
        assertThat(calc("-5 + 20", Map.of())).isEqualByComparingTo("15");
        assertThat(calc("2.5 * .4", Map.of())).isEqualByComparingTo("1");
        assertThat(calc("100 / 3", Map.of())).isEqualByComparingTo("33.33333333333333333333333333333333");
    }

    @Test
    void variablesAreReadInAnySpelling() {
        Map<Ref, String> values = Map.of(new GroupRef(1), "40", new ItemRef(7), "25",
                new IncomeRef("netto_nach_steuern"), "5000");
        assertThat(calc("200 - abos", values)).isEqualByComparingTo("160");
        assertThat(calc("Abos + Handy_Abo", values)).isEqualByComparingTo("65");
        assertThat(calc("netto_nach_steuern * 0.3", values)).isEqualByComparingTo("1500");
    }

    @Test
    void unknownNamesAndBrokenFormulasAreRefused() {
        assertThatThrownBy(() -> Formula.typed("200 - streaming", LOOKUP))
                .isInstanceOfSatisfying(FormulaException.class, e -> {
                    assertThat(e.code()).isEqualTo(Formula.UNKNOWN_NAME);
                    assertThat(e.detail()).isEqualTo("streaming");
                });
        for (String broken : new String[] {"", "  ", "200 -", "(200", "200)", "2 ** 3", "abos 3", "1.2.3", "5 % 2",
                "{g1}", "abos.x"}) {
            assertThatThrownBy(() -> Formula.typed(broken, LOOKUP)).as(broken)
                    .isInstanceOfSatisfying(FormulaException.class, e -> assertThat(e.code()).isEqualTo(Formula.SYNTAX));
        }
    }

    @Test
    void theStoredFormKeepsIdsSoRenamingChangesOnlyTheText() {
        Formula f = Formula.typed("(Miete + abos) / 2 - netto * 0", LOOKUP);
        assertThat(f.stored()).isEqualTo("({i8} + {g1}) / 2 - netto * 0");

        Formula back = Formula.stored(f.stored());
        Map<Ref, String> renamed = Map.of(new ItemRef(8), "wohnung", new GroupRef(1), "streaming");
        assertThat(back.show(renamed::get)).isEqualTo("(wohnung + streaming) / 2 - netto * 0");
        assertThat(back.refs()).containsExactly(new ItemRef(8), new GroupRef(1), new IncomeRef("netto"));
    }

    @Test
    void aCopyPointsAtItsOwnGroupsAndPositions() {
        Formula copy = Formula.stored("{i8} + {g1} + {i9}").remap(Map.of(1L, 11L), Map.of(8L, 18L, 9L, 19L));
        assertThat(copy.stored()).isEqualTo("{i18} + {g11} + {i19}");
    }

    @Test
    void aDivisorWithoutVariablesThatIsZeroIsFoundBeforeCalculating() {
        assertThat(Formula.typed("abos / 0", LOOKUP).dividesByZero()).isTrue();
        assertThat(Formula.typed("abos / (2 - 2)", LOOKUP).dividesByZero()).isTrue();
        assertThat(Formula.typed("abos / miete", LOOKUP).dividesByZero()).isFalse();
        assertThat(Formula.typed("abos / 2", LOOKUP).dividesByZero()).isFalse();
        assertThatThrownBy(() -> calc("200 / miete", Map.of())).isInstanceOf(Formula.DivisionByZero.class);
    }

    @Test
    void plainNumbersAreAmountsNotFormulas() {
        assertThat(Formula.isNumber("120")).isTrue();
        assertThat(Formula.isNumber(" 12.50 ")).isTrue();
        assertThat(Formula.isNumber("12 + 1")).isFalse();
        assertThat(Formula.isNumber("abos")).isFalse();
    }
}
