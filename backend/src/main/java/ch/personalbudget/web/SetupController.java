package ch.personalbudget.web;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.BonusRow;
import ch.personalbudget.data.Rows.DeductionRow;
import ch.personalbudget.data.Rows.EmployerData;
import ch.personalbudget.data.Rows.EmployerRow;
import ch.personalbudget.data.Rows.MunicipalityRow;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.TaxRowEntry;
import ch.personalbudget.data.SalaryChangeRepo;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.security.AppUser;
import ch.personalbudget.tax.EstvClient;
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
import org.springframework.transaction.annotation.Transactional;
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
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Employers (start salary, pay model, dated deductions and bonuses), municipalities and tax tables. */
@RestController
@RequestMapping("/api")
public class SetupController {

    /** AHV, ALV and NBU as fractions (0.053 = 5.3 %), the pension fund as CHF per month. */
    public record DeductionValues(
            @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal ahvRate,
            @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal alvRate,
            @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal nbuRate,
            @NotNull @DecimalMin("0") BigDecimal pkMonthly) {
    }

    /** A monthly bonus version. validFrom is ignored for a new employer: the bonus is valid from the entry date. */
    public record BonusValues(LocalDate validFrom, @NotNull @DecimalMin("0") BigDecimal amount) {
    }

    /**
     * thirteenthMonths: months (1 to 12) in which a part of the 13th salary is paid out; empty = spread over all
     * payments. deduction is only used when an employer is created: it is valid from the entry date.
     * hasMonthlyBonus missing = off. bonuses are new versions to save with the employer (a version on the same date
     * is replaced); versions not named are kept.
     */
    public record EmployerBody(
            @NotBlank @Size(max = 200) String name,
            @NotNull LocalDate startDate,
            LocalDate endDate,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal baseGrossMonthly,
            boolean hasThirteenthSalary,
            @Min(1) @Max(26) int paymentsPerYear,
            List<@Min(1) @Max(12) Integer> thirteenthMonths,
            @Valid DeductionValues deduction,
            Boolean hasMonthlyBonus,
            List<@NotNull @Valid BonusValues> bonuses) {
    }

    public record DeductionBody(
            @NotNull LocalDate validFrom,
            @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal ahvRate,
            @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal alvRate,
            @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal nbuRate,
            @NotNull @DecimalMin("0") BigDecimal pkMonthly) {
    }

    public record EmployerView(EmployerRow employer, List<DeductionRow> deductions, List<BonusRow> bonuses) {
    }

    /** estvId (optional) is the ESTV location id of a place found with the search. */
    public record MunicipalityBody(@NotBlank @Size(max = 200) String name, @Size(max = 5) String canton,
                                   @Size(max = 50) String estvId) {
    }

    public record TaxRowBody(@NotNull @DecimalMin("0") BigDecimal income, @NotNull @DecimalMin("0") BigDecimal tax) {
    }

    public record TaxTableBody(@NotEmpty List<@Valid TaxRowBody> rows) {
    }

    public record TaxPreviewBody(@NotNull Long municipalityId, @Min(2000) @Max(2200) int year,
                                 @NotBlank String taxCivilStatus, @NotBlank String taxDenomination,
                                 @Min(0) @Max(30) int taxChildren, @DecimalMin("0") BigDecimal taxPartnerIncome,
                                 @DecimalMin("0") BigDecimal taxWealth) {
    }

    /** estimatedFrom: year of the table standing in for a missing one, else null. */
    public record TaxPreview(List<TaxRowEntry> rows, Integer estimatedFrom) {
    }

    private final PeopleRepo people;
    private final SalaryChangeRepo salaryChanges;
    private final ScenarioRepo scenarios;
    private final TaxProfileService profiles;
    private final TaxFetchService fetch;
    private final EstvClient estv;
    private final Clock clock;
    private Instant lastSearch = Instant.EPOCH;

    public SetupController(PeopleRepo people, SalaryChangeRepo salaryChanges, ScenarioRepo scenarios,
                           TaxProfileService profiles, TaxFetchService fetch, EstvClient estv, Clock clock) {
        this.salaryChanges = salaryChanges;
        this.estv = estv;
        this.clock = clock;
        this.people = people;
        this.scenarios = scenarios;
        this.profiles = profiles;
        this.fetch = fetch;
    }

    // ---- employers ----

    @GetMapping("/employers")
    public List<EmployerView> employers(@AuthenticationPrincipal AppUser me) {
        return people.employers(me.id()).stream().map(this::view).toList();
    }

    @PostMapping("/employers")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public EmployerView addEmployer(@AuthenticationPrincipal AppUser me, @Valid @RequestBody EmployerBody body) {
        EmployerData data = data(me, body, null);
        if (body.deduction() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DEDUCTION_REQUIRED");
        }
        long id = people.insertEmployer(me.id(), data);
        DeductionValues d = body.deduction();
        people.upsertDeduction(id, data.startDate(), d.ahvRate(), d.alvRate(), d.nbuRate(), d.pkMonthly());
        for (BonusValues b : bonuses(body)) {
            people.upsertBonus(id, data.startDate(), b.amount());
        }
        fetch.requestCheck(me.id(), false);
        return view(me, id);
    }

    /** Name, dates, start salary, pay model and monthly bonus. Raises and deductions have their own endpoints. */
    @PutMapping("/employers/{id}")
    @Transactional
    public EmployerView updateEmployer(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                                       @Valid @RequestBody EmployerBody body) {
        employer(me, id);
        EmployerData data = data(me, body, id);
        if (salaryChanges.forEmployer(id).stream().anyMatch(c -> c.effectiveOn().isBefore(data.startDate()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CHANGE_BEFORE_START");
        }
        if (bonuses(body).stream().anyMatch(b -> b.validFrom() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BONUS_DATE_REQUIRED");
        }
        people.updateEmployer(me.id(), id, data);
        bonuses(body).forEach(b -> people.upsertBonus(id, b.validFrom(), b.amount()));
        return view(me, id);
    }

    @DeleteMapping("/employers/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEmployer(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        employer(me, id);
        people.deleteEmployer(me.id(), id);
    }

    /** A new version of the deductions, valid from a date. A version on the same date is replaced. */
    @PostMapping("/employers/{id}/deductions")
    public EmployerView saveDeduction(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                                      @Valid @RequestBody DeductionBody b) {
        employer(me, id);
        people.upsertDeduction(id, b.validFrom(), b.ahvRate(), b.alvRate(), b.nbuRate(), b.pkMonthly());
        fetch.requestCheck(me.id(), false); // rates are part of the tax table profile
        return view(me, id);
    }

    @DeleteMapping("/employers/{id}/deductions/{deductionId}")
    public EmployerView deleteDeduction(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                                        @PathVariable long deductionId) {
        employer(me, id);
        people.findDeduction(id, deductionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
        if (people.deductions(id).size() < 2) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "LAST_DEDUCTION");
        }
        people.deleteDeduction(id, deductionId);
        return view(me, id);
    }

    private static List<BonusValues> bonuses(EmployerBody body) {
        return body.bonuses() == null ? List.of() : body.bonuses();
    }

    private EmployerView view(AppUser me, long id) {
        return view(employer(me, id));
    }

    private EmployerView view(EmployerRow e) {
        return new EmployerView(e, people.deductions(e.id()), people.bonuses(e.id()));
    }

    /** Checks the body and turns it into the stored form. selfId is the employer being changed (null when new). */
    private EmployerData data(AppUser me, EmployerBody b, Long selfId) {
        String name = b.name().trim();
        if (people.employers(me.id()).stream()
                .anyMatch(e -> e.name().equalsIgnoreCase(name) && (selfId == null || e.id() != selfId))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
        }
        if (b.endDate() != null && b.endDate().isBefore(b.startDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_PERIOD");
        }
        List<Integer> months = b.hasThirteenthSalary() && b.thirteenthMonths() != null
                ? b.thirteenthMonths().stream().distinct().sorted().toList() : List.of();
        return new EmployerData(name, b.startDate(), b.endDate(), b.baseGrossMonthly(), b.hasThirteenthSalary(),
                b.paymentsPerYear(), months, Boolean.TRUE.equals(b.hasMonthlyBonus()));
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
        String name = b.name().trim();
        String canton = b.canton() == null || b.canton().isBlank() ? null : b.canton().trim().toUpperCase();
        String estvId = b.estvId() == null || b.estvId().isBlank() ? null : b.estvId().trim();
        if (people.municipalityNameExists(me.id(), name)) {
            // two places can share a name (Mels SG / Mels elsewhere): the canton tells them apart
            if (canton == null || people.municipalityNameExists(me.id(), name + " (" + canton + ")")) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
            }
            name = name + " (" + canton + ")";
        }
        long id = people.insertMunicipality(me.id(), name, canton, estvId);
        fetch.requestCheck(me.id(), false);
        return people.findMunicipality(me.id(), id).orElseThrow();
    }

    /**
     * Looks a place up at the ESTV (postcode or name, for example "8887 Mels"). One request per call, started by
     * the user; calls closer than 1 second apart are refused so the service is never hammered.
     */
    @GetMapping("/municipalities/search")
    public List<EstvClient.Location> searchMunicipalities(@RequestParam String q,
                                                           @RequestParam(required = false) Integer year) {
        String search = q.trim();
        if (search.length() < 2 || search.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_SEARCH");
        }
        synchronized (this) {
            Instant now = clock.instant();
            if (now.isBefore(lastSearch.plusSeconds(1))) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "SEARCH_TOO_FAST");
            }
            lastSearch = now;
        }
        try {
            return estv.searchLocation(search, year != null ? year : LocalDate.now(clock).getYear());
        } catch (EstvClient.TooManyRequests e) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "ESTV_TOO_MANY_REQUESTS");
        } catch (EstvClient.EstvException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "ESTV_UNAVAILABLE");
        }
    }

    // ---- tax table of a scenario (manual import; the automatic fetch will use the same storage) ----

    @GetMapping("/scenarios/{id}/tax-table")
    public Map<String, Object> taxTable(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        ScenarioRow s = scenario(me, id);
        if (s.municipalityId() == null) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "NO_MUNICIPALITY");
        }
        TaxProfile profile = profiles.profile(s);
        List<TaxRowEntry> rows = people.taxRows(me.id(), s.municipalityId(), s.year(), profile.hash());
        return Map.of("year", s.year(), "municipalityId", s.municipalityId(), "rows", rows);
    }

    /**
     * The table that belongs to tax inputs which may not be saved yet (the scenario dialog shows it before saving).
     * Like the calculation it falls back to the latest complete table of the municipality and household;
     * estimatedFrom is then the year of that table. Nothing is saved or fetched.
     */
    @PostMapping("/scenarios/{id}/tax-table/preview")
    public TaxPreview previewTaxTable(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                                      @Valid @RequestBody TaxPreviewBody body) {
        scenario(me, id);
        if (people.findMunicipality(me.id(), body.municipalityId()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_MUNICIPALITY");
        }
        TaxProfile profile = profiles.profile(me.id(), body.year(), body.taxCivilStatus(), body.taxDenomination(),
                body.taxChildren(), body.taxPartnerIncome(), body.taxWealth());
        List<TaxRowEntry> rows = people.taxRows(me.id(), body.municipalityId(), body.year(), profile.hash());
        if (!rows.isEmpty()) {
            return new TaxPreview(rows, null);
        }
        return people.estimateTable(me.id(), body.municipalityId(), profile.householdHash())
                .map(t -> new TaxPreview(people.taxRowsOf(t.id()), t.year()))
                .orElseGet(() -> new TaxPreview(List.of(), null));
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
        TaxProfile profile = profiles.profile(s);
        people.replaceTaxTable(me.id(), s.municipalityId(), s.year(), profile.hash(), profile.householdHash(),
                "MANUAL", rows);
        return Map.of("imported", rows.size());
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
