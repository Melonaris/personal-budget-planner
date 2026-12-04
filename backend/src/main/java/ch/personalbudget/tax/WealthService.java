package ch.personalbudget.tax;

import ch.personalbudget.data.LedgerRepo;
import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.service.CalculationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

/**
 * Taxable wealth of a tax year: the balance on 31 December of the year before, summed over the savings funds
 * (emergency fund, investment fund, savings account). The pillar 3a is not counted (pension assets).
 * Without ledger data the manual wealth of the scenario is used.
 */
@Service
public class WealthService {

    public enum Source { LEDGER, MANUAL }

    public record Wealth(BigDecimal amount, Source source) {
    }

    private static final BigDecimal ROUND_TO = BigDecimal.valueOf(1000);

    private final LedgerRepo ledger;
    private final ScenarioRepo scenarios;

    public WealthService(LedgerRepo ledger, ScenarioRepo scenarios) {
        this.ledger = ledger;
        this.scenarios = scenarios;
    }

    /** Exact wealth (not rounded). */
    public Wealth wealth(long userId, int taxYear, BigDecimal manualWealth) {
        LocalDate cutoff = LocalDate.of(taxYear - 1, 12, 31);
        Map<String, BigDecimal> balances = ledger.balancesUntil(userId, cutoff);
        balances.remove(CalculationService.PILLAR_3A);
        // primary positions (locked money like Säule 3a) never count as wealth
        scenarios.findBase(userId).ifPresent(b -> scenarios.targets(b.id()).stream()
                .filter(t -> "PRIMARY".equals(t.kind())).forEach(t -> balances.remove(t.name())));
        if (balances.isEmpty()) {
            return new Wealth(manualWealth == null ? BigDecimal.ZERO : manualWealth, Source.MANUAL);
        }
        BigDecimal sum = balances.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Wealth(sum.max(BigDecimal.ZERO), Source.LEDGER);
    }

    /** The wealth that is sent to the ESTV and goes into the profile hash: rounded to CHF 1'000. */
    public static BigDecimal roundForTax(BigDecimal wealth) {
        return wealth.divide(ROUND_TO, 0, RoundingMode.HALF_UP).multiply(ROUND_TO);
    }
}
