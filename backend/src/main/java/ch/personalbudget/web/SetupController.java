package ch.personalbudget.web;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.EmployerRow;
import ch.personalbudget.data.Rows.MunicipalityRow;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.TaxRowEntry;
import ch.personalbudget.data.Rows.YearSettingsRow;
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

    /** estvId (optional) is the ESTV location id of a place found with the search. */
    public record MunicipalityBody(@NotBlank @Size(max = 200) String name, @Size(max = 5) String canton,
                                   @Size(max = 50) String estvId) {
    }

    public record TaxRowBody(@NotNull @DecimalMin("0") BigDecimal income, @NotNull @DecimalMin("0") BigDecimal tax) {
    }

    public record TaxTableBody(@NotEmpty List<@Valid TaxRowBody> rows) {
    }

    private final PeopleRepo people;
    private final ScenarioRepo scenarios;
    private final TaxProfileService profiles;
    private final TaxFetchService fetch;
    private final EstvClient estv;
    private final Clock clock;
    private Instant lastSearch = Instant.EPOCH;

    public SetupController(PeopleRepo people, ScenarioRepo scenarios, TaxProfileService profiles,
                           TaxFetchService fetch, EstvClient estv, Clock clock) {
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
        return people.employers(me.id()).stream().map(e -> new EmployerView(e, people.yearSettings(e.id()))).toList();
    }

    @PostMapping("/employers")
    @ResponseStatus(HttpStatus.CREATED)
    public EmployerRow addEmployer(@AuthenticationPrincipal AppUser me, @Valid @RequestBody EmployerBody body) {
        String name = body.name().trim();
        if (people.employers(me.id()).stream().anyMatch(e -> e.name().equalsIgnoreCase(name))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
        }
        return employer(me, people.insertEmployer(me.id(), name));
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
