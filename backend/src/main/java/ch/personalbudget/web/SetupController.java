package ch.personalbudget.web;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.EmployerRow;
import ch.personalbudget.data.Rows.MunicipalityRow;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.TaxRowEntry;
import ch.personalbudget.data.Rows.YearSettingsRow;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.security.AppUser;
import ch.personalbudget.tax.TaxFetchService;
import ch.personalbudget.tax.TaxProfile;
import ch.personalbudget.tax.TaxProfileService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Employers with yearly salary settings, municipalities and tax tables. */
@RestController
@RequestMapping("/api")
public class SetupController {

    public record EmployerBody(@NotBlank @Size(max = 200) String name) {
    }

    public record YearSettingsBody(
            @NotNull @DecimalMin("0") BigDecimal baseGrossMonthly,
            boolean hasThirteenthSalary,
            @Min(1) @Max(26) int paymentsPerYear,
            @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal ahvRate,
            @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal alvRate,
            @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal nbuRate,
            @NotNull @DecimalMin("0") BigDecimal pkMonthly,
            String notes) {
    }

    public record EmployerView(EmployerRow employer, List<YearSettingsRow> years) {
    }

    public record MunicipalityBody(@NotBlank @Size(max = 200) String name, @Size(max = 5) String canton) {
    }

    public record TaxRowBody(@NotNull @DecimalMin("0") BigDecimal income, @NotNull @DecimalMin("0") BigDecimal tax) {
    }

    public record TaxTableBody(@NotEmpty List<@Valid TaxRowBody> rows) {
    }

    private final PeopleRepo people;
    private final ScenarioRepo scenarios;
    private final TaxProfileService profiles;
    private final TaxFetchService fetch;

    public SetupController(PeopleRepo people, ScenarioRepo scenarios, TaxProfileService profiles,
                           TaxFetchService fetch) {
        this.people = people;
        this.scenarios = scenarios;
        this.profiles = profiles;
        this.fetch = fetch;
    }

    // ---- employers ----

    @GetMapping("/employers")
    public List<EmployerView> employers(@AuthenticationPrincipal AppUser me) {
        return people.employers(me.id()).stream().map(e -> new EmployerView(e, people.yearSettings(e.id()))).toList();
    }

    @PostMapping("/employers")
    @ResponseStatus(HttpStatus.CREATED)
    public EmployerRow addEmployer(@AuthenticationPrincipal AppUser me, @Valid @RequestBody EmployerBody body) {
        return employer(me, people.insertEmployer(me.id(), body.name().trim()));
    }

    @DeleteMapping("/employers/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEmployer(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        employer(me, id);
        people.deleteEmployer(me.id(), id);
    }

    /** Rates, salary and PK of one employer for one year. Can be changed at any time. */
    @PutMapping("/employers/{id}/years/{year}")
    public YearSettingsRow saveYear(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                                    @PathVariable int year, @Valid @RequestBody YearSettingsBody b) {
        employer(me, id);
        if (year < 2000 || year > 2200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_YEAR");
        }
        people.upsertYearSettings(id, year, b.baseGrossMonthly(), b.hasThirteenthSalary(), b.paymentsPerYear(),
                b.ahvRate(), b.alvRate(), b.nbuRate(), b.pkMonthly(), b.notes());
        fetch.requestCheck(me.id(), false); // rates are part of the tax table profile
        return people.findYearSettings(id, year).orElseThrow();
    }

    // ---- municipalities ----

    @GetMapping("/municipalities")
    public List<MunicipalityRow> municipalities(@AuthenticationPrincipal AppUser me) {
        return people.municipalities(me.id());
    }

    @PostMapping("/municipalities")
    @ResponseStatus(HttpStatus.CREATED)
    public MunicipalityRow addMunicipality(@AuthenticationPrincipal AppUser me,
                                           @Valid @RequestBody MunicipalityBody b) {
        long id = people.insertMunicipality(me.id(), b.name().trim(), b.canton());
        fetch.requestCheck(me.id(), false);
        return people.findMunicipality(me.id(), id).orElseThrow();
    }

    // ---- tax table of a scenario (manual import; the automatic fetch will use the same storage) ----

    @GetMapping("/scenarios/{id}/tax-table")
    public Map<String, Object> taxTable(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        ScenarioRow s = scenario(me, id);
        if (s.municipalityId() == null) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "NO_MUNICIPALITY");
        }
        TaxProfile profile = profiles.profile(s).orElseThrow(() -> unprocessable("NO_SALARY_SETTINGS"));
        List<TaxRowEntry> rows = people.taxRows(me.id(), s.municipalityId(), s.year(), profile.hash());
        return Map.of("year", s.year(), "municipalityId", s.municipalityId(), "rows", rows);
    }

    @PutMapping("/scenarios/{id}/tax-table")
    public Map<String, Object> importTaxTable(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                                              @Valid @RequestBody TaxTableBody body) {
        ScenarioRow s = scenario(me, id);
        if (s.municipalityId() == null) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "NO_MUNICIPALITY");
        }
        Set<BigDecimal> seen = new HashSet<>();
        for (TaxRowBody r : body.rows()) {
            if (!seen.add(r.income().stripTrailingZeros())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DUPLICATE_INCOME_STEP");
            }
        }
        List<TaxRowEntry> rows = body.rows().stream()
                .map(r -> new TaxRowEntry(r.income(), r.tax()))
                .sorted((a, b) -> a.income().compareTo(b.income())).toList();
        TaxProfile profile = profiles.profile(s).orElseThrow(() -> unprocessable("NO_SALARY_SETTINGS"));
        people.replaceTaxTable(me.id(), s.municipalityId(), s.year(), profile.hash(), profile.householdHash(),
                "MANUAL", rows);
        return Map.of("imported", rows.size());
    }

    private static ResponseStatusException unprocessable(String code) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, code);
    }

    private EmployerRow employer(AppUser me, long id) {
        return people.findEmployer(me.id(), id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }

    private ScenarioRow scenario(AppUser me, long id) {
        return scenarios.find(me.id(), id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }
}
