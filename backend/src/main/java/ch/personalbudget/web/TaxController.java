package ch.personalbudget.web;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.TaxTableRow;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.data.SettingsRepo;
import ch.personalbudget.tax.TaxFetchService;
import ch.personalbudget.tax.TaxProfile;
import ch.personalbudget.tax.TaxProfileService;
import ch.personalbudget.tax.WealthService;
import ch.personalbudget.web.SetupController.TaxPreviewBody;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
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
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

/** Inputs of the automatic tax fetch (birthday, wealth) and the state of a scenario's tax table. */
@RestController
@RequestMapping("/api")
public class TaxController {

    /** Personal settings: the birthday (tax). */
    public record SettingsBody(LocalDate birthday) {
    }

    /** exact: the wealth as calculated; rounded: what is sent to the tax calculator (CHF 1'000 steps). */
    public record WealthView(int taxYear, LocalDate asOf, BigDecimal exact, BigDecimal rounded, String source) {
    }

    /**
     * state: OK (own table), ESTIMATE (table of an earlier year in use, a fetch is pending),
     * MISSING (nothing to calculate with). fetched / needed: rows already there / wanted; error: last error code.
     * loading: rows are being fetched right now; queued: waiting for the fetch worker; planned: a saved scenario
     * uses these inputs, so they get fetched at all.
     */
    public record TaxStatus(String state, Integer estimatedFrom, int fetched, int needed, String error,
                            Instant lastAttemptAt, Integer age, BigDecimal wealth, String wealthSource,
                            boolean loading, boolean queued, boolean planned) {
    }

    private final PeopleRepo people;
    private final ScenarioRepo scenarios;
    private final TaxProfileService profiles;
    private final WealthService wealth;
    private final TaxFetchService fetch;
    private final SettingsRepo appSettings;

    public TaxController(PeopleRepo people, ScenarioRepo scenarios, TaxProfileService profiles, WealthService wealth,
                         TaxFetchService fetch, SettingsRepo appSettings) {
        this.people = people;
        this.scenarios = scenarios;
        this.profiles = profiles;
        this.wealth = wealth;
        this.fetch = fetch;
        this.appSettings = appSettings;
    }

    // ---- personal settings ----

    @GetMapping("/settings")
    public SettingsBody settings() {
        return new SettingsBody(appSettings.birthday());
    }

    @PutMapping("/settings")
    public SettingsBody saveSettings(@RequestBody SettingsBody body) {
        LocalDate b = body.birthday();
        if (b != null && (b.isAfter(LocalDate.now()) || b.getYear() < 1900)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_BIRTHDAY");
        }
        appSettings.setBirthday(b);
        fetch.requestCheck(false);
        return settings();
    }

    // ---- wealth of a tax year ----

    @GetMapping("/wealth/{taxYear}")
    public WealthView wealthView(@PathVariable int taxYear) {
        checkYear(taxYear);
        // the manual wealth field belongs to scenarios; the base scenario's value is the fallback shown here
        BigDecimal manual = scenarios.findBase().map(ScenarioRow::taxWealth).orElse(null);
        var w = wealth.wealth(taxYear, manual);
        return new WealthView(taxYear, LocalDate.of(taxYear - 1, 12, 31), w.amount(),
                WealthService.roundForTax(w.amount()), w.source().name());
    }

    // ---- state of a scenario's tax table ----

    @GetMapping("/scenarios/{id}/tax-status")
    public TaxStatus status(@PathVariable long id) {
        ScenarioRow s = scenario(id);
        if (s.municipalityId() == null) {
            return new TaxStatus("MISSING", null, 0, fetch.steps().size(), null, null, null, null, null, false, false,
                    false);
        }
        return statusOf(s.municipalityId(), s.year(), profiles.profile(s),
                wealth.wealth(s.year(), s.taxWealth()).source());
    }

    /** The same for tax inputs that need not be saved yet (the scenario dialog shows the progress of its inputs). */
    @PostMapping("/scenarios/{id}/tax-status/preview")
    public TaxStatus previewStatus(@PathVariable long id,
                                   @Valid @RequestBody TaxPreviewBody body) {
        scenario(id);
        if (people.findMunicipality(body.municipalityId()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_MUNICIPALITY");
        }
        TaxProfile profile = profiles.profile(body.year(), body.taxCivilStatus(), body.taxDenomination(),
                body.taxChildren(), body.taxPartnerIncome(), body.taxWealth());
        return statusOf(body.municipalityId(), body.year(), profile,
                wealth.wealth(body.year(), body.taxWealth()).source());
    }

    private TaxStatus statusOf(long municipalityId, int year, TaxProfile p, WealthService.Source source) {
        int needed = fetch.steps().size();
        Optional<TaxTableRow> table = people.findTaxTable(municipalityId, year, p.hash());
        if (table.isPresent() && "OK".equals(table.get().status())) {
            int rows = people.taxRowsOf(table.get().id()).size();
            return new TaxStatus("OK", null, rows, rows, null, table.get().lastAttemptAt(), p.age(), p.wealth(),
                    source.name(), false, false, true);
        }
        int fetched = table.map(t -> people.taxRowsOf(t.id()).size()).orElse(0);
        String error = table.map(TaxTableRow::lastError).orElse(null);
        Instant last = table.map(TaxTableRow::lastAttemptAt).orElse(null);
        var estimate = people.estimateTable(municipalityId, p.householdHash());
        boolean planned = fetch.needs().stream().anyMatch(n -> n.municipality().id() == municipalityId
                && n.scenario().year() == year && n.profile().hash().equals(p.hash()));
        boolean loading = table.map(t -> fetch.isLoading(t.id())).orElse(false);
        boolean queued = !loading && planned && error == null && fetch.isCheckPending();
        return new TaxStatus(estimate.isPresent() ? "ESTIMATE" : "MISSING", estimate.map(TaxTableRow::year).orElse(null),
                fetched, needed, error, last, p.age(), p.wealth(), source.name(), loading, queued, planned);
    }

    /** "Try again now": also retries a table that failed recently. The fetch itself runs in the background. */
    @PostMapping("/scenarios/{id}/tax-status/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void retry(@PathVariable long id) {
        scenario(id);
        fetch.requestCheck(true);
    }

    private ScenarioRow scenario(long id) {
        return scenarios.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }

    private static void checkYear(int year) {
        if (year < 2000 || year > 2200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_YEAR");
        }
    }
}
