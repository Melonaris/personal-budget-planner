package ch.personalbudget.web;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.SalaryChangeRow;
import ch.personalbudget.data.SalaryChangeRepo;
import ch.personalbudget.security.AppUser;
import ch.personalbudget.service.CalculationService;
import ch.personalbudget.service.SalaryChangeService;
import ch.personalbudget.service.SalaryChangeService.ChangeView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Salary-change log and the "what if" calculation. Both are separate from the budget:
 * nothing here changes a scenario, a salary setting or a tax table.
 */
@RestController
@RequestMapping("/api")
public class SalaryChangeController {

    public record ChangeBody(@NotNull Long employerId, @NotNull LocalDate effectiveOn,
                             @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal grossMonthly,
                             @Size(max = 100) String position,
                             @Pattern(regexp = "PROMOTION|DEMOTION|RAISE|CUT") String changeType) {

        /** Only a promotion or demotion has a position; a blank one is no position. */
        public ChangeBody {
            position = hasPosition(changeType) && position != null && !position.isBlank() ? position.strip() : null;
        }

        @AssertTrue
        public boolean isPositionGiven() {
            return !hasPosition(changeType) || position != null;
        }

        private static boolean hasPosition(String type) {
            return "PROMOTION".equals(type) || "DEMOTION".equals(type);
        }
    }

    private final SalaryChangeRepo repo;
    private final SalaryChangeService service;
    private final PeopleRepo people;
    private final CalculationService calculation;

    public SalaryChangeController(SalaryChangeRepo repo, SalaryChangeService service, PeopleRepo people,
                                  CalculationService calculation) {
        this.repo = repo;
        this.service = service;
        this.people = people;
        this.calculation = calculation;
    }

    @GetMapping("/salary-changes")
    public List<ChangeView> list(@AuthenticationPrincipal AppUser me) {
        return service.views(me.id());
    }

    @PostMapping("/salary-changes")
    @ResponseStatus(HttpStatus.CREATED)
    public SalaryChangeRow create(@AuthenticationPrincipal AppUser me, @Valid @RequestBody ChangeBody b) {
        checkEmployer(me, b);
        return get(me, repo.insert(me.id(), b.employerId(), b.effectiveOn(), b.grossMonthly(), b.position(),
                b.changeType()));
    }

    @PutMapping("/salary-changes/{id}")
    public SalaryChangeRow update(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                                  @Valid @RequestBody ChangeBody b) {
        get(me, id);
        checkEmployer(me, b);
        repo.update(me.id(), id, b.employerId(), b.effectiveOn(), b.grossMonthly(), b.position(),
                b.changeType());
        return get(me, id);
    }

    @DeleteMapping("/salary-changes/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        get(me, id);
        repo.delete(me.id(), id);
    }

    /** What would net, tax and surplus be with this monthly gross? Calculated only, never saved. */
    @GetMapping("/scenarios/{id}/what-if")
    public CalculationService.Calculation whatIf(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                                                 @RequestParam BigDecimal gross) {
        if (gross.signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_GROSS");
        }
        return calculation.calculate(me.id(), id, gross);
    }

    private SalaryChangeRow get(AppUser me, long id) {
        return repo.find(me.id(), id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }

    /** The employer must exist and the change must not lie before the entry date (that is the start salary). */
    private void checkEmployer(AppUser me, ChangeBody b) {
        var employer = people.findEmployer(me.id(), b.employerId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_EMPLOYER"));
        if (b.effectiveOn().isBefore(employer.startDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CHANGE_BEFORE_START");
        }
    }
}
