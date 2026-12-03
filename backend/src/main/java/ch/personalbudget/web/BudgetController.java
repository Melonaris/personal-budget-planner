package ch.personalbudget.web;

import ch.personalbudget.data.AccountRepo;
import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.GroupRow;
import ch.personalbudget.data.Rows.ItemRow;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.ScenarioSettings;
import ch.personalbudget.data.Rows.TargetRow;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.security.AppUser;
import ch.personalbudget.service.CalculationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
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
import java.util.List;
import java.util.Map;

/** Scenarios, budget groups, budget items, savings targets and the calculation. */
@RestController
@RequestMapping("/api")
public class BudgetController {

    // ---- request bodies (validated) ----

    public record ScenarioBody(
            @NotBlank @Size(max = 200) String name,
            Long employerId,
            @Min(2000) @Max(2200) int year,
            Long municipalityId,
            @NotBlank @Pattern(regexp = "[A-Z_]{3,30}") String taxCivilStatus,
            @NotBlank @Pattern(regexp = "[A-Z_]{3,30}") String taxDenomination,
            @Min(0) @Max(30) int taxChildren,
            @DecimalMin("0") BigDecimal taxPartnerIncome,
            @DecimalMin("0") BigDecimal taxWealth,
            @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal safetyMargin,
            @NotNull @DecimalMin("0") @DecimalMax("5") BigDecimal homeofficeDays,
            @NotNull @DecimalMin("0") @DecimalMax("52") BigDecimal holidayWeeks,
            @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal savingsThreshold,
            @NotNull @DecimalMin("0") BigDecimal pillar3aYearly,
            @Min(0) @Max(120) int emergencyMonths,
            @NotNull @DecimalMin("0") BigDecimal emergencyBalance,
            @Size(max = 5) List<Long> extraEmployerIds) {

        ScenarioSettings toSettings() {
            return new ScenarioSettings(name.trim(), employerId, year, municipalityId, taxCivilStatus,
                    taxDenomination, taxChildren, taxPartnerIncome, taxWealth, safetyMargin, homeofficeDays,
                    holidayWeeks, savingsThreshold, pillar3aYearly, emergencyMonths, emergencyBalance);
        }
    }

    public record NewScenario(@NotBlank @Size(max = 200) String name, Long copyFromId) {
    }

    public record GroupBody(@NotBlank @Size(max = 200) String name, Boolean active, Integer sortOrder) {
    }

    public record ItemBody(
            @NotBlank @Size(max = 200) String name,
            @NotNull @DecimalMin("0") BigDecimal amount,
            @Min(1) @Max(366) Integer timesPerYear,
            @Pattern(regexp = "FIXED|SHARED|PER_WEEK|PER_WORKDAY") String kind,
            @Min(1) @Max(20) Integer sharedBy,
            Boolean active,
            Boolean essential,
            String note,
            Integer sortOrder,
            Long accountId) {
    }

    public record TargetBody(@NotBlank String name, @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal share,
                             boolean emergencyFund, Long accountId) {
    }

    public record GroupView(GroupRow group, List<ItemRow> items) {
    }

    public record ScenarioDetail(ScenarioRow scenario, List<GroupView> groups, List<TargetRow> savingsTargets,
                                 List<Long> extraEmployerIds) {
    }

    private final ScenarioRepo scenarios;
    private final PeopleRepo people;
    private final CalculationService calculation;
    private final AccountRepo accounts;

    public BudgetController(ScenarioRepo scenarios, PeopleRepo people, CalculationService calculation,
                            AccountRepo accounts) {
        this.scenarios = scenarios;
        this.people = people;
        this.calculation = calculation;
        this.accounts = accounts;
    }

    // ---- scenarios ----

    @GetMapping("/scenarios")
    public List<ScenarioRow> list(@AuthenticationPrincipal AppUser me) {
        return scenarios.list(me.id());
    }

    @GetMapping("/scenarios/{id}")
    public ScenarioDetail detail(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        ScenarioRow s = scenario(me, id);
        List<GroupView> groups = scenarios.groups(id).stream()
                .map(g -> new GroupView(g, scenarios.items(g.id()))).toList();
        return new ScenarioDetail(s, groups, scenarios.targets(id), scenarios.extraEmployers(id));
    }

    /** Creates a scenario as a full copy of another one (default: the base scenario "Monatsbudget"). */
    @PostMapping("/scenarios")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> create(@AuthenticationPrincipal AppUser me, @Valid @RequestBody NewScenario body) {
        ScenarioRow source = body.copyFromId() != null
                ? scenario(me, body.copyFromId())
                : scenarios.findBase(me.id()).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "NO_BASE_SCENARIO"));
        String name = body.name().trim();
        if (scenarios.nameExists(me.id(), name, -1)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
        }
        return Map.of("id", scenarios.copy(me.id(), source, name));
    }

    @PutMapping("/scenarios/{id}")
    public ScenarioRow update(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                              @Valid @RequestBody ScenarioBody body) {
        ScenarioRow current = scenario(me, id);
        ScenarioSettings settings = body.toSettings();
        if (current.isBase() && !settings.name().equals(current.name())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BASE_SCENARIO_NAME_FIXED");
        }
        if (scenarios.nameExists(me.id(), settings.name(), id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
        }
        if (settings.employerId() != null && people.findEmployer(me.id(), settings.employerId()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_EMPLOYER");
        }
        if (settings.municipalityId() != null && people.findMunicipality(me.id(), settings.municipalityId()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_MUNICIPALITY");
        }
        // a missing list leaves the further jobs as they are; an empty list removes them
        boolean changeJobs = body.extraEmployerIds() != null;
        List<Long> extra = changeJobs ? body.extraEmployerIds() : scenarios.extraEmployers(id);
        if (!extra.isEmpty() && settings.employerId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "NO_EMPLOYER");
        }
        if (extra.stream().distinct().count() != extra.size() || extra.contains(settings.employerId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DUPLICATE_EMPLOYER");
        }
        if (extra.stream().anyMatch(e -> people.findEmployer(me.id(), e).isEmpty())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_EMPLOYER");
        }
        scenarios.update(me.id(), id, settings);
        if (changeJobs) {
            scenarios.replaceExtraEmployers(id, extra);
        }
        return scenario(me, id);
    }

    @DeleteMapping("/scenarios/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        ScenarioRow s = scenario(me, id);
        if (s.isBase()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BASE_SCENARIO_CANNOT_BE_DELETED");
        }
        scenarios.delete(me.id(), id);
    }

    @PutMapping("/scenarios/{id}/savings-targets")
    public List<TargetRow> replaceTargets(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                                          @RequestBody List<@Valid TargetBody> body) {
        scenario(me, id);
        body.forEach(t -> checkAccount(me, t.accountId()));
        BigDecimal sum = body.stream().map(TargetBody::share).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (!body.isEmpty() && sum.compareTo(BigDecimal.ONE) != 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SHARES_MUST_BE_100_PERCENT");
        }
        if (body.stream().filter(TargetBody::emergencyFund).count() > 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ONLY_ONE_EMERGENCY_FUND");
        }
        scenarios.replaceTargets(id, body.stream()
                .map(t -> new TargetRow(0, id, t.name(), t.share(), t.emergencyFund(), 0, t.accountId())).toList());
        return scenarios.targets(id);
    }

    // ---- groups ----

    @PostMapping("/scenarios/{id}/groups")
    @ResponseStatus(HttpStatus.CREATED)
    public GroupRow addGroup(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                             @Valid @RequestBody GroupBody body) {
        scenario(me, id);
        int order = body.sortOrder() != null ? body.sortOrder() : scenarios.groups(id).size();
        long gid = scenarios.insertGroup(id, body.name().trim(), body.active() == null || body.active(), order);
        return group(me, gid);
    }

    @PutMapping("/groups/{id}")
    public GroupRow updateGroup(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                                @Valid @RequestBody GroupBody body) {
        GroupRow g = group(me, id);
        scenarios.updateGroup(id, body.name().trim(), body.active() == null ? g.active() : body.active(),
                body.sortOrder() == null ? g.sortOrder() : body.sortOrder());
        return group(me, id);
    }

    @DeleteMapping("/groups/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteGroup(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        group(me, id);
        scenarios.deleteGroup(id);
    }

    // ---- items ----

    @PostMapping("/groups/{id}/items")
    @ResponseStatus(HttpStatus.CREATED)
    public ItemRow addItem(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                           @Valid @RequestBody ItemBody b) {
        group(me, id);
        checkAccount(me, b.accountId());
        int order = b.sortOrder() != null ? b.sortOrder() : scenarios.items(id).size();
        long iid = scenarios.insertItem(id, b.name().trim(), b.amount(), orElse(b.timesPerYear(), 12),
                b.kind() == null ? "FIXED" : b.kind(), orElse(b.sharedBy(), 1), flag(b.active(), true),
                flag(b.essential(), false), b.note(), order, b.accountId());
        return item(me, iid);
    }

    @PutMapping("/items/{id}")
    public ItemRow updateItem(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                              @Valid @RequestBody ItemBody b) {
        ItemRow i = item(me, id);
        checkAccount(me, b.accountId());
        scenarios.updateItem(id, b.name().trim(), b.amount(), orElse(b.timesPerYear(), i.timesPerYear()),
                b.kind() == null ? i.kind() : b.kind(), orElse(b.sharedBy(), i.sharedBy()),
                flag(b.active(), i.active()), flag(b.essential(), i.essential()),
                b.note() == null ? i.note() : b.note(), orElse(b.sortOrder(), i.sortOrder()), b.accountId());
        return item(me, id);
    }

    @DeleteMapping("/items/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteItem(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        item(me, id);
        scenarios.deleteItem(id);
    }

    // ---- calculation ----

    @GetMapping("/scenarios/{id}/calculation")
    public CalculationService.Calculation calculate(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        return calculation.calculate(me.id(), id);
    }

    @GetMapping("/scenarios/{id}/required-gross")
    public CalculationService.RequiredGross requiredGross(@AuthenticationPrincipal AppUser me,
                                                          @PathVariable long id,
                                                          @RequestParam(required = false) BigDecimal target) {
        return calculation.requiredGross(me.id(), id, target);
    }

    // ---- helpers: 404 for anything that is not the user's own ----

    private ScenarioRow scenario(AppUser me, long id) {
        return scenarios.find(me.id(), id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }

    private GroupRow group(AppUser me, long id) {
        return scenarios.findGroup(me.id(), id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }

    private ItemRow item(AppUser me, long id) {
        return scenarios.findItem(me.id(), id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }

    /** An account id, if given, must belong to the user. */
    private void checkAccount(AppUser me, Long accountId) {
        if (accountId != null && accounts.find(me.id(), accountId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_ACCOUNT");
        }
    }

    private static int orElse(Integer value, int fallback) {
        return value == null ? fallback : value;
    }

    private static boolean flag(Boolean value, boolean fallback) {
        return value == null ? fallback : value;
    }
}
