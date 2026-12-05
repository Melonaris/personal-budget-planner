package ch.personalbudget.web;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.SalaryChangeRow;
import ch.personalbudget.data.SalaryChangeRepo;
import ch.personalbudget.service.SalaryChangeService;
import ch.personalbudget.service.SalaryChangeService.ChangeView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Salary-change log. It is separate from the budget:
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

    public SalaryChangeController(SalaryChangeRepo repo, SalaryChangeService service, PeopleRepo people) {
        this.repo = repo;
        this.service = service;
        this.people = people;
    }

    @GetMapping("/salary-changes")
    public List<ChangeView> list() {
        return service.views();
    }

    @PostMapping("/salary-changes")
    @ResponseStatus(HttpStatus.CREATED)
    public SalaryChangeRow create(@Valid @RequestBody ChangeBody b) {
        checkEmployer(b);
        return get(repo.insert(b.employerId(), b.effectiveOn(), b.grossMonthly(), b.position(),
                b.changeType()));
    }

    @PutMapping("/salary-changes/{id}")
    public SalaryChangeRow update(@PathVariable long id,
                                  @Valid @RequestBody ChangeBody b) {
        get(id);
        checkEmployer(b);
        repo.update(id, b.employerId(), b.effectiveOn(), b.grossMonthly(), b.position(),
                b.changeType());
        return get(id);
    }

    @DeleteMapping("/salary-changes/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        get(id);
        repo.delete(id);
    }

    private SalaryChangeRow get(long id) {
        return repo.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }

    /** The employer must exist and the change must not lie before the entry date (that is the start salary). */
    private void checkEmployer(ChangeBody b) {
        var employer = people.findEmployer(b.employerId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_EMPLOYER"));
        if (b.effectiveOn().isBefore(employer.startDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CHANGE_BEFORE_START");
        }
    }
}
