package ch.personalbudget.web;

import ch.personalbudget.calc.Money;
import ch.personalbudget.data.AccountRepo;
import ch.personalbudget.data.CreditRepo;
import ch.personalbudget.data.Rows.CreditRow;
import ch.personalbudget.data.Rows.DrawRow;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.service.CreditService;
import ch.personalbudget.service.CreditService.CreditView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * The credits with their draws (the monthly payment is calculated, never typed in), and which of them
 * are part of a scenario.
 */
@RestController
@RequestMapping("/api")
public class CreditController {

    public record DrawBody(@NotNull LocalDate date,
                           @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal amount) {
    }

    /** yearlyRate is a fraction (0.007 = 0.7 %), like the salary rates. interestFrom null: from the first draw. */
    public record CreditBody(
            @NotBlank @Size(max = 200) String name,
            @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal yearlyRate,
            LocalDate interestFrom,
            @NotNull LocalDate repaymentStart,
            @Min(1) @Max(1200) int runtimeMonths,
            Boolean essential,
            Long accountId,
            @NotNull List<@Valid DrawBody> draws) {
    }

    public record PaidOffBody(@NotNull Boolean paidOff) {
    }

    public record AddBody(@NotNull Long creditId) {
    }

    public record SwitchBody(@NotNull Boolean active) {
    }

    private final ScenarioRepo scenarios;
    private final CreditRepo repo;
    private final AccountRepo accounts;
    private final CreditService credits;
    private final Clock clock;

    public CreditController(ScenarioRepo scenarios, CreditRepo repo, AccountRepo accounts, CreditService credits,
                            Clock clock) {
        this.scenarios = scenarios;
        this.repo = repo;
        this.accounts = accounts;
        this.credits = credits;
        this.clock = clock;
    }

    @GetMapping("/credits")
    public List<CreditView> list() {
        return credits.views();
    }

    @PostMapping("/credits")
    @ResponseStatus(HttpStatus.CREATED)
    public CreditView create(@Valid @RequestBody CreditBody b) {
        CreditRow row = toRow(b, -1);
        return credits.view(credit(repo.insert(row, toDraws(b, row))));
    }

    @PutMapping("/credits/{id}")
    public CreditView update(@PathVariable long id,
                             @Valid @RequestBody CreditBody b) {
        credit(id);
        CreditRow row = toRow(b, id);
        repo.update(id, row, toDraws(b, row));
        return credits.view(credit(id));
    }

    /** Paid off: gone from every budget, kept for reference. Taking it back returns it to the budgets it was in. */
    @PutMapping("/credits/{id}/paid-off")
    public CreditView setPaidOff(@PathVariable long id,
                                 @Valid @RequestBody PaidOffBody b) {
        credit(id);
        repo.setPaidOff(id, b.paidOff() ? LocalDate.now(clock) : null);
        return credits.view(credit(id));
    }

    @DeleteMapping("/credits/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        credit(id);
        repo.delete(id);
    }

    // ---- credits in a scenario (GET /scenarios/{id} lists them) ----

    @PostMapping("/scenarios/{id}/credits")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addToScenario(@PathVariable long id,
                              @Valid @RequestBody AddBody b) {
        scenario(id);
        if (CreditService.finishedOn(credit(b.creditId()), LocalDate.now(clock))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "CREDIT_PAID_OFF");
        }
        repo.addToScenario(id, b.creditId());
    }

    /** Only for trying things out: in the base scenario a credit always follows its dates. */
    @PutMapping("/scenarios/{id}/credits/{creditId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void switchInScenario(@PathVariable long id,
                                 @PathVariable long creditId, @Valid @RequestBody SwitchBody b) {
        if (scenario(id).isBase()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BASE_SCENARIO_HAS_NO_SWITCHES");
        }
        if (!repo.switchInScenario(id, creditId, b.active())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND");
        }
    }

    @DeleteMapping("/scenarios/{id}/credits/{creditId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeFromScenario(@PathVariable long id,
                                   @PathVariable long creditId) {
        scenario(id);
        if (!repo.removeFromScenario(id, creditId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND");
        }
    }

    public record CurvePoint(String month, BigDecimal balance) {
    }

    public record Curve(String repaymentStart, BigDecimal monthlyPayment, List<CurvePoint> points) {
    }

    /** Balance at the start of each month: growing with interest until the repayment starts, then falling to 0. */
    @GetMapping("/credits/{id}/curve")
    public Curve curve(@PathVariable long id) {
        CreditRow c = credit(id);
        return new Curve(YearMonth.from(c.repaymentStart()).toString(), credits.view(c).summary().monthlyPayment(),
                credits.curve(c).stream()
                        .map(p -> new CurvePoint(p.month().toString(), Money.round(p.balance(), 2))).toList());
    }

    /** id -1: a new credit. */
    private CreditRow toRow(CreditBody b, long id) {
        if (b.accountId() != null && accounts.find(b.accountId()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_ACCOUNT");
        }
        String name = b.name().trim();
        if (repo.nameExists(name, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
        }
        return new CreditRow(id, name, b.yearlyRate(), b.interestFrom(), b.repaymentStart(),
                b.runtimeMonths(), b.essential() != null && b.essential(), b.accountId(), null);
    }

    /** A draw after the repayment start makes no sense: reject it with a code the UI can translate. */
    private static List<DrawRow> toDraws(CreditBody b, CreditRow row) {
        List<DrawRow> draws = b.draws().stream().map(d -> new DrawRow(0, row.id(), d.date(), d.amount())).toList();
        try {
            CreditService.summary(row, draws);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DRAW_AFTER_REPAYMENT_START");
        }
        return draws;
    }

    private ScenarioRow scenario(long id) {
        return scenarios.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }

    private CreditRow credit(long id) {
        return repo.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }
}
