package ch.personalbudget.web;

import ch.personalbudget.data.AccountRepo;
import ch.personalbudget.data.Rows.CreditRow;
import ch.personalbudget.data.Rows.DrawRow;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.security.AppUser;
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
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
import java.time.LocalDate;
import java.util.List;

/** Credits of a scenario, with their draws. The monthly payment is calculated, never typed in. */
@RestController
@RequestMapping("/api")
public class CreditController {

    public record DrawBody(@NotNull LocalDate date,
                           @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal amount) {
    }

    /** yearlyRate is a fraction (0.007 = 0.7 %), like the salary rates. */
    public record CreditBody(
            @NotBlank @Size(max = 200) String name,
            @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal yearlyRate,
            @NotNull LocalDate repaymentStart,
            @Min(1) @Max(1200) int runtimeMonths,
            Boolean active,
            Boolean autoActivate,
            Boolean essential,
            Long accountId,
            @NotNull List<@Valid DrawBody> draws) {
    }

    private final ScenarioRepo scenarios;
    private final AccountRepo accounts;
    private final CreditService credits;

    public CreditController(ScenarioRepo scenarios, AccountRepo accounts, CreditService credits) {
        this.scenarios = scenarios;
        this.accounts = accounts;
        this.credits = credits;
    }

    @GetMapping("/scenarios/{id}/credits")
    public List<CreditView> list(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        scenario(me, id);
        return credits.views(id);
    }

    @PostMapping("/scenarios/{id}/credits")
    @ResponseStatus(HttpStatus.CREATED)
    public CreditView create(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                             @Valid @RequestBody CreditBody b) {
        scenario(me, id);
        CreditRow row = toRow(me, b, null);
        if (scenarios.creditNameExists(id, row.name(), -1)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
        }
        List<DrawRow> draws = toDraws(b, row);
        long cid = scenarios.insertCredit(id, row);
        scenarios.replaceDraws(cid, draws);
        return credits.view(credit(me, cid));
    }

    @PutMapping("/credits/{id}")
    public CreditView update(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                             @Valid @RequestBody CreditBody b) {
        CreditRow current = credit(me, id);
        CreditRow row = toRow(me, b, current);
        if (scenarios.creditNameExists(current.scenarioId(), row.name(), id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
        }
        List<DrawRow> draws = toDraws(b, row);
        scenarios.updateCredit(id, row);
        scenarios.replaceDraws(id, draws);
        return credits.view(credit(me, id));
    }

    @DeleteMapping("/credits/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        credit(me, id);
        scenarios.deleteCredit(id);
    }

    public record CurvePoint(String month, BigDecimal balance) {
    }

    public record Curve(String repaymentStart, BigDecimal monthlyPayment, List<CurvePoint> points) {
    }

    /** Balance at the start of each month: growing with interest until the repayment starts, then falling to 0. */
    @GetMapping("/credits/{id}/curve")
    public Curve curve(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        CreditRow c = credit(me, id);
        List<DrawRow> draws = scenarios.draws(id);
        var calc = new ch.personalbudget.calc.CreditCalculator.Credit(c.yearlyRate(), c.repaymentStart(),
                c.runtimeMonths(), draws.stream()
                .map(d -> new ch.personalbudget.calc.CreditCalculator.Draw(d.drawDate(), d.amount())).toList());
        var points = ch.personalbudget.calc.CreditCalculator.balanceCurve(calc).stream()
                .map(p -> new CurvePoint(p.month().toString(),
                        ch.personalbudget.calc.Money.round(p.balance(), 2))).toList();
        return new Curve(java.time.YearMonth.from(c.repaymentStart()).toString(),
                CreditService.summary(c, draws).monthlyPayment(), points);
    }

    private CreditRow toRow(AppUser me, CreditBody b, CreditRow current) {
        if (b.accountId() != null && accounts.find(me.id(), b.accountId()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_ACCOUNT");
        }
        return new CreditRow(current == null ? 0 : current.id(), current == null ? 0 : current.scenarioId(),
                b.name().trim(), b.yearlyRate(), b.repaymentStart(), b.runtimeMonths(),
                b.active() != null && b.active(), b.autoActivate() == null || b.autoActivate(),
                b.essential() != null && b.essential(), b.accountId());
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

    private ScenarioRow scenario(AppUser me, long id) {
        return scenarios.find(me.id(), id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }

    private CreditRow credit(AppUser me, long id) {
        return scenarios.findCredit(me.id(), id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }
}
