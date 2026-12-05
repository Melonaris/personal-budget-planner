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
import ch.personalbudget.service.CreditService;
import ch.personalbudget.service.CreditService.BudgetCredit;
import ch.personalbudget.service.LedgerService;
import ch.personalbudget.tax.TaxFetchService;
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
import java.util.stream.Collectors;

/** Scenarios, budget groups, budget items, savings targets and the calculation. */
@RestController
@RequestMapping("/api")
public class BudgetController {

    // ---- request bodies (validated) ----

    public record ScenarioBody(
            @NotBlank @Size(max = 200) String name,
            Long employerId,
            @Min(2000) @Max(2200) int year,
            /** true: always the current year; null keeps the stored value. */
            Boolean yearFollowsCurrent,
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
            @NotNull @DecimalMin("0") BigDecimal emergencyBalance) {

        ScenarioSettings toSettings(boolean storedFollowsCurrent) {
            return new ScenarioSettings(name.trim(), employerId, year,
                    yearFollowsCurrent == null ? storedFollowsCurrent : yearFollowsCurrent, municipalityId,
                    taxCivilStatus,
                    taxDenomination, taxChildren, taxPartnerIncome, taxWealth, safetyMargin, homeofficeDays,
                    holidayWeeks, savingsThreshold, pillar3aYearly, emergencyMonths, emergencyBalance);
        }
    }

    /**
     * settings (optional) replace the copied ones right away, savingsHidden (optional) shows or hides the Sparen
     * group. Without them the new scenario is a plain copy.
     */
    public record NewScenario(@NotBlank @Size(max = 200) String name, Long copyFromId, @Valid ScenarioBody settings,
                              Boolean savingsHidden) {
    }

    /** hidden: only for the Sparen group; null keeps the stored value. */
    public record GroupBody(@NotBlank @Size(max = 200) String name, Boolean active, Integer sortOrder,
                            Boolean hidden) {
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
            Long accountId,
            /** Sparen group only: PRIMARY or SECONDARY; null keeps the stored value. */
            @Pattern(regexp = "PRIMARY|SECONDARY") String savingsSlot,
            /** Sparen group only: true = Freiverfügbar, false = Gebunden; null keeps the stored value. */
            Boolean free) {
    }

    /**
     * kind FIXED: up to amount (x timesPerYear / 12) per month, served first. PERCENT: share of the rest (shares of all PERCENT
     * entries add up to 100 %). Limit (limitAmount or limitMonths) and startBalance are optional.
     */
    public record TargetBody(@NotBlank String name, @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal share,
                             boolean emergencyFund, Long accountId,
                             @Pattern(regexp = "PRIMARY|FIXED|PERCENT") String kind, @DecimalMin("0") BigDecimal amount,
                             @Min(1) @Max(12) Integer timesPerYear,
                             @DecimalMin("0") BigDecimal limitAmount, @Min(0) @Max(240) Integer limitMonths,
                             @DecimalMin("0") BigDecimal startBalance,
                             /** Percentage position that takes the rounding rest; at most one, without a limit. */
                             Boolean roundingSink) {
    }

    public record GroupView(GroupRow group, List<ItemRow> items) {
    }

    /** credits: the ones added to this scenario that are not paid off yet. */
    public record ScenarioDetail(ScenarioRow scenario, List<GroupView> groups, List<TargetRow> savingsTargets,
                                 List<BudgetCredit> credits) {
    }

    private final ScenarioRepo scenarios;
    private final PeopleRepo people;
    private final CalculationService calculation;
    private final AccountRepo accounts;
    private final TaxFetchService fetch;
    private final LedgerService ledger;
    private final CreditService credits;

    public BudgetController(ScenarioRepo scenarios, PeopleRepo people, CalculationService calculation,
                            AccountRepo accounts, TaxFetchService fetch, LedgerService ledger,
                            CreditService credits) {
        this.credits = credits;
        this.fetch = fetch;
        this.ledger = ledger;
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
        return new ScenarioDetail(s, groups, scenarios.targets(id), credits.ofScenario(me.id(), id));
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
        // check everything before copying, so a refused request leaves no half-made scenario behind
        ScenarioSettings settings = null;
        if (body.settings() != null) {
            settings = body.settings().toSettings(source.yearFollowsCurrent()).withName(name);
            checkReferences(me, settings);
        }
        if (Boolean.TRUE.equals(body.savingsHidden()) && scenarios.groups(source.id()).stream()
                .anyMatch(g -> "SAVINGS".equals(g.kind()) && !scenarios.items(g.id()).isEmpty())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SAVINGS_NOT_EMPTY");
        }
        long id = scenarios.copy(me.id(), source, name);
        if (settings != null) {
            scenarios.update(me.id(), id, settings);
        }
        if (body.savingsHidden() != null) {
            scenarios.groups(id).stream().filter(g -> "SAVINGS".equals(g.kind()))
                    .forEach(g -> scenarios.setGroupHidden(g.id(), body.savingsHidden()));
        }
        if (settings != null) {
            fetch.requestCheck(me.id(), false);
        }
        return Map.of("id", id);
    }

    @PutMapping("/scenarios/{id}")
    public ScenarioRow update(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                              @Valid @RequestBody ScenarioBody body) {
        ScenarioRow current = scenario(me, id);
        ScenarioSettings settings = body.toSettings(current.yearFollowsCurrent());
        if (current.isBase() && !settings.name().equals(current.name())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BASE_SCENARIO_NAME_FIXED");
        }
        if (scenarios.nameExists(me.id(), settings.name(), id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
        }
        checkReferences(me, settings);
        scenarios.update(me.id(), id, settings);
        fetch.requestCheck(me.id(), false);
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
        if (body.stream().anyMatch(t -> t.timesPerYear() != null && !List.of(1, 2, 4, 12).contains(t.timesPerYear()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_INTERVAL");
        }
        List<TargetBody> percent = body.stream().filter(t -> t.kind() == null || "PERCENT".equals(t.kind())).toList();
        BigDecimal sum = percent.stream().map(TargetBody::share).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (!percent.isEmpty() && sum.compareTo(BigDecimal.ONE) != 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SHARES_MUST_BE_100_PERCENT");
        }
        if (body.stream().filter(TargetBody::emergencyFund).count() > 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ONLY_ONE_EMERGENCY_FUND");
        }
        List<TargetBody> sinks = body.stream().filter(t -> Boolean.TRUE.equals(t.roundingSink())).toList();
        if (sinks.size() > 1 || sinks.stream().anyMatch(t -> !percent.contains(t) || t.emergencyFund()
                || t.limitAmount() != null || t.limitMonths() != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_ROUNDING_SINK");
        }
        scenarios.replaceTargets(id, body.stream()
                .map(t -> new TargetRow(0, id, t.name(), t.kind() == null || "PERCENT".equals(t.kind()) ? t.share() : BigDecimal.ZERO,
                        t.emergencyFund(), 0, t.accountId(), t.kind() == null ? "PERCENT" : t.kind(),
                        t.amount() == null ? BigDecimal.ZERO : t.amount(),
                        t.timesPerYear() == null ? 12 : t.timesPerYear(), t.limitAmount(),
                        t.limitMonths(), t.startBalance(),
                        Boolean.TRUE.equals(t.roundingSink()))).toList());
        if (scenarios.find(me.id(), id).map(ScenarioRow::isBase).orElse(false)) {
            ledger.syncStartBalances(me.id()); // a new position with a start balance gets its opening entry
        }
        return scenarios.targets(id);
    }

    // ---- groups ----

    @PostMapping("/scenarios/{id}/groups")
    @ResponseStatus(HttpStatus.CREATED)
    public GroupRow addGroup(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                             @Valid @RequestBody GroupBody body) {
        scenario(me, id);
        checkSwitch(me, id, true, body.active());
        int order = body.sortOrder() != null ? body.sortOrder() : scenarios.nextGroupOrder(id);
        long gid = scenarios.insertGroup(id, body.name().trim(), body.active() == null || body.active(), order);
        return group(me, gid);
    }

    @PutMapping("/groups/{id}")
    public GroupRow updateGroup(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                                @Valid @RequestBody GroupBody body) {
        GroupRow g = group(me, id);
        checkSwitch(me, g.scenarioId(), g.active(), body.active());
        scenarios.updateGroup(id, body.name().trim(), body.active() == null ? g.active() : body.active(),
                body.sortOrder() == null ? g.sortOrder() : body.sortOrder());
        if (body.hidden() != null && body.hidden() != g.hidden()) {
            if (!"SAVINGS".equals(g.kind())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ONLY_SAVINGS_CAN_BE_HIDDEN");
            }
            if (body.hidden() && !scenarios.items(id).isEmpty()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "SAVINGS_NOT_EMPTY");
            }
            scenarios.setGroupHidden(id, body.hidden());
        }
        return group(me, id);
    }

    @DeleteMapping("/groups/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteGroup(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        if ("SAVINGS".equals(group(me, id).kind())) {
            // the Sparen group always exists; it can only be hidden in the scenario settings
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SAVINGS_GROUP_REQUIRED");
        }
        scenarios.deleteGroup(id);
    }

    // ---- items ----

    @PostMapping("/groups/{id}/items")
    @ResponseStatus(HttpStatus.CREATED)
    public ItemRow addItem(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                           @Valid @RequestBody ItemBody b) {
        checkSwitch(me, group(me, id).scenarioId(), true, b.active());
        checkAccount(me, b.accountId());
        int order = b.sortOrder() != null ? b.sortOrder() : scenarios.nextItemOrder(id);
        long iid = scenarios.insertItem(id, b.name().trim(), b.amount(), orElse(b.timesPerYear(), 12),
                b.kind() == null ? "FIXED" : b.kind(), orElse(b.sharedBy(), 1), flag(b.active(), true),
                flag(b.essential(), false), b.note(), order, b.accountId(), b.savingsSlot(), flag(b.free(), false));
        return item(me, iid);
    }

    @PutMapping("/items/{id}")
    public ItemRow updateItem(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                              @Valid @RequestBody ItemBody b) {
        ItemRow i = item(me, id);
        checkSwitch(me, group(me, i.groupId()).scenarioId(), i.active(), b.active());
        checkAccount(me, b.accountId());
        scenarios.updateItem(id, b.name().trim(), b.amount(), orElse(b.timesPerYear(), i.timesPerYear()),
                b.kind() == null ? i.kind() : b.kind(), orElse(b.sharedBy(), i.sharedBy()),
                flag(b.active(), i.active()), flag(b.essential(), i.essential()),
                b.note() == null ? i.note() : b.note(), orElse(b.sortOrder(), i.sortOrder()), b.accountId(),
                b.savingsSlot() == null ? i.savingsSlot() : b.savingsSlot(), flag(b.free(), i.free()));
        return item(me, id);
    }

    @DeleteMapping("/items/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteItem(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        item(me, id);
        scenarios.deleteItem(id);
    }

    // ---- order: each call takes all ids of the list, in their new order ----

    /** All groups except the Sparen group, which always stays last. */
    @PutMapping("/scenarios/{id}/groups/order")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void orderGroups(@AuthenticationPrincipal AppUser me, @PathVariable long id, @RequestBody List<Long> ids) {
        scenario(me, id);
        NewOrder.checkSameIds(ids, scenarios.groups(id).stream().filter(g -> !"SAVINGS".equals(g.kind()))
                .map(GroupRow::id).toList());
        scenarios.orderGroups(ids);
    }

    @PutMapping("/groups/{id}/items/order")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void orderItems(@AuthenticationPrincipal AppUser me, @PathVariable long id, @RequestBody List<Long> ids) {
        group(me, id);
        NewOrder.checkSameIds(ids, scenarios.items(id).stream().map(ItemRow::id).toList());
        scenarios.orderItems(ids);
    }

    /** PRIMARY positions stay before FIXED ones and those before PERCENT ones: the order they are paid in. */
    @PutMapping("/scenarios/{id}/savings-targets/order")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void orderTargets(@AuthenticationPrincipal AppUser me, @PathVariable long id, @RequestBody List<Long> ids) {
        scenario(me, id);
        Map<Long, String> kinds = scenarios.targets(id).stream()
                .collect(Collectors.toMap(TargetRow::id, TargetRow::kind));
        NewOrder.checkSameIds(ids, kinds.keySet());
        List<String> rules = List.of("PRIMARY", "FIXED", "PERCENT");
        for (int i = 1; i < ids.size(); i++) {
            if (rules.indexOf(kinds.get(ids.get(i - 1))) > rules.indexOf(kinds.get(ids.get(i)))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ORDER_MIXES_RULES");
            }
        }
        scenarios.orderTargets(ids);
    }

    // ---- calculation ----

    @GetMapping("/scenarios/{id}/calculation")
    public CalculationService.Calculation calculate(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        return calculation.calculate(me.id(), id);
    }

    @GetMapping("/scenarios/{id}/calculation/without-tax")
    public CalculationService.Calculation calculateWithoutTax(@AuthenticationPrincipal AppUser me,
                                                              @PathVariable long id) {
        return calculation.calculateWithoutTax(me.id(), id);
    }

    // ---- helpers: 404 for anything that is not the user's own ----

    private void checkReferences(AppUser me, ScenarioSettings settings) {
        if (settings.employerId() != null && people.findEmployer(me.id(), settings.employerId()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_EMPLOYER");
        }
        if (settings.municipalityId() != null && people.findMunicipality(me.id(), settings.municipalityId()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_MUNICIPALITY");
        }
    }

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

    /**
     * The base scenario shows what is real: nothing in it can be switched off, only deleted. What was already off
     * can be switched on again.
     */
    private void checkSwitch(AppUser me, long scenarioId, boolean current, Boolean wanted) {
        if (current && Boolean.FALSE.equals(wanted) && scenario(me, scenarioId).isBase()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BASE_SCENARIO_HAS_NO_SWITCHES");
        }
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
