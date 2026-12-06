package ch.personalbudget.web;

import ch.personalbudget.data.Rows.LedgerEntryRow;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.service.LedgerService;
import ch.personalbudget.service.LedgerService.Chart;
import ch.personalbudget.service.LedgerService.Horizon;
import ch.personalbudget.service.LedgerService.State;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

/** The savings ledger (real balances, booked monthly) and the savings chart data. */
@RestController
@RequestMapping("/api")
public class LedgerController {

    public record LedgerView(State state, List<LedgerEntryRow> entries) {
    }

    /** balances: fund name -> opening balance; funds left out start at 0. */
    public record OpeningBody(@NotNull Map<String, BigDecimal> balances) {
    }

    public record EntryBody(
            @NotBlank @Size(max = 200) String fund,
            @NotBlank @Pattern(regexp = "DEPOSIT|WITHDRAWAL|CORRECTION") String kind,
            @NotNull LocalDate date,
            @NotNull BigDecimal amount,
            @Size(max = 500) String note) {
    }

    public record BalanceBody(@NotNull BigDecimal balance) {
    }

    private final LedgerService ledger;
    private final ScenarioRepo scenarios;

    public LedgerController(LedgerService ledger, ScenarioRepo scenarios) {
        this.ledger = ledger;
        this.scenarios = scenarios;
    }

    /** Catches up missed month-ends first, so the list is always complete. */
    @GetMapping("/ledger")
    public LedgerView view() {
        String error = ledger.catchUp().orElse(null);
        return new LedgerView(ledger.state(error), ledger.entries());
    }

    @PostMapping("/ledger/opening")
    @ResponseStatus(HttpStatus.CREATED)
    public LedgerView open(@Valid @RequestBody OpeningBody body) {
        ledger.open(body.balances());
        return view();
    }

    @PostMapping("/ledger/entries")
    @ResponseStatus(HttpStatus.CREATED)
    public LedgerEntryRow addEntry(@Valid @RequestBody EntryBody b) {
        return ledger.addEntry(b.fund(), b.kind(), b.date(), b.amount(), b.note());
    }

    @DeleteMapping("/ledger/entries/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEntry(@PathVariable long id) {
        ledger.deleteEntry(id);
    }

    /** The emergency balance of the budget: books the difference as a correction. */
    @PutMapping("/ledger/emergency-balance")
    public LedgerView setEmergencyBalance(@Valid @RequestBody BalanceBody b) {
        ledger.setEmergencyBalance(b.balance());
        return view();
    }

    /** Sets one fund to a new balance: the difference is booked as a deposit or withdrawal. */
    public record FundBalanceBody(@NotBlank String fund, @NotNull @DecimalMin("0") BigDecimal balance) {
    }

    @PutMapping("/ledger/balance")
    public LedgerView setBalance(@Valid @RequestBody FundBalanceBody b) {
        ledger.setBalance(b.fund(), b.balance());
        return view();
    }

    @GetMapping("/scenarios/{id}/savings-chart")
    public Chart chart(@PathVariable long id,
                       @RequestParam(defaultValue = "THIS_YEAR") Horizon horizon,
                       @RequestParam(required = false) String until) {
        scenarios.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
        ledger.catchUp();
        return ledger.chart(id, horizon, until == null ? null : month(until));
    }

    /** "2031-03"; anything else is a 400 the frontend can translate. */
    private static YearMonth month(String text) {
        try {
            return YearMonth.parse(text);
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_MONTH");
        }
    }
}
