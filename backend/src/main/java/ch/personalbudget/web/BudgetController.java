package ch.personalbudget.web;

import ch.personalbudget.calc.Formula.GroupRef;
import ch.personalbudget.calc.Formula.ItemRef;
import ch.personalbudget.calc.Formula.Ref;
import ch.personalbudget.data.AccountRepo;
import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.GroupRow;
import ch.personalbudget.data.Rows.ItemRow;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.ScenarioSettings;
import ch.personalbudget.data.Rows.ShareTargetRow;
import ch.personalbudget.data.Rows.TargetRow;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.service.CalculationService;
import ch.personalbudget.service.CreditService;
import ch.personalbudget.service.CreditService.BudgetCredit;
import ch.personalbudget.service.FormulaService;
import ch.personalbudget.service.LedgerService;
import ch.personalbudget.tax.TaxFetchService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
            @DecimalMin("0") BigDecimal taxWealth,
            @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal safetyMargin,
            @NotNull @DecimalMin("0") @DecimalMax("5") BigDecimal homeofficeDays,
            @NotNull @DecimalMin("0") @DecimalMax("52") BigDecimal holidayWeeks,
            @NotNull @DecimalMin("0") BigDecimal pillar3aYearly,
            @Min(0) @Max(120) int emergencyMonths,
            @NotNull @DecimalMin("0") BigDecimal emergencyBalance) {

        ScenarioSettings toSettings(boolean storedFollowsCurrent) {
            return new ScenarioSettings(name.trim(), employerId, year,
                    yearFollowsCurrent == null ? storedFollowsCurrent : yearFollowsCurrent, municipalityId,
                    taxCivilStatus,
                    taxDenomination, taxChildren, taxWealth, safetyMargin, homeofficeDays,
                    holidayWeeks, pillar3aYearly, emergencyMonths, emergencyBalance);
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
            Boolean free,
            /**
             * The amount as a formula, such as "200 - abos" (then amount is ignored); empty = a plain amount,
             * null keeps the stored formula. Formulas are monthly only, Fester or Geteilter Betrag only.
             */
            @Size(max = 2000) String formula) {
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
                             Boolean roundingSink,
                             @Size(max = 500) String note,
                             /** Marks a Fixbetrag (PRIMARY) position as notwendig (an essential cost, highlighted in the "Notwendige" view); ignored for other kinds. */
                             Boolean essential) {
    }

    /**
     * Target share of a group or position: percent (a whole number) of base, at least or at most; pill ALWAYS shows
     * it also when met, WARNINGS only when missed.
     */
    public record ShareTargetBody(@NotNull @DecimalMin("0") @DecimalMax("999") @Digits(integer = 3, fraction = 0) BigDecimal percent,
                                  @NotNull @Pattern(regexp = "NECESSARY|NET_AFTER_TAX|NET|GROSS") String base,
                                  @NotNull @Pattern(regexp = "AT_LEAST|AT_MOST") String mode,
                                  @NotNull @Pattern(regexp = "ALWAYS|WARNINGS") String pill) {

        ShareTargetRow toRow(Long groupId, Long itemId) {
            return new ShareTargetRow(0, groupId, itemId, percent.intValueExact(), base, mode, pill);
        }
    }

    public record GroupView(GroupRow group, List<ItemRow> items) {
    }

    /**
     * credits: the ones added to this scenario that are not paid off yet. variables: what a formula can use (the
     * income variables brutto, netto and netto_nach_steuern come on top).
     */
    /** shareTargets: the target shares of the groups (the Sparen group's is the savings target) and positions. */
    public record ScenarioDetail(ScenarioRow scenario, List<GroupView> groups, List<TargetRow> savingsTargets,
                                 List<BudgetCredit> credits, List<FormulaService.Variable> variables,
                                 List<ShareTargetRow> shareTargets) {
    }

    private final ScenarioRepo scenarios;
    private final PeopleRepo people;
    private final CalculationService calculation;
    private final AccountRepo accounts;
    private final TaxFetchService fetch;
    private final LedgerService ledger;
    private final CreditService credits;
    private final FormulaService formulas;

    public BudgetController(ScenarioRepo scenarios, PeopleRepo people, CalculationService calculation,
                            AccountRepo accounts, TaxFetchService fetch, LedgerService ledger,
                            CreditService credits, FormulaService formulas) {
        this.credits = credits;
        this.formulas = formulas;
        this.fetch = fetch;
        this.ledger = ledger;
        this.scenarios = scenarios;
        this.people = people;
        this.calculation = calculation;
        this.accounts = accounts;
    }

    // ---- scenarios ----

    @GetMapping("/scenarios")
    public List<ScenarioRow> list() {
        return scenarios.list();
    }

    @GetMapping("/scenarios/{id}")
    public ScenarioDetail detail(@PathVariable long id) {
        ScenarioRow s = scenario(id);
        FormulaService.Budget budget = formulas.budget(id);
        List<GroupView> groups = scenarios.groups(id).stream()
                .map(g -> new GroupView(g, scenarios.items(g.id()).stream().map(budget::shown).toList())).toList();
        return new ScenarioDetail(s, groups, scenarios.targets(id), credits.ofScenario(id), budget.list(),
                scenarios.shareTargets(id));
    }

    /** Creates a scenario as a full copy of another one (default: the base scenario "Monatsbudget"). */
    @PostMapping("/scenarios")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> create(@Valid @RequestBody NewScenario body) {
        ScenarioRow source = body.copyFromId() != null
                ? scenario(body.copyFromId())
                : scenarios.findBase().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "NO_BASE_SCENARIO"));
        String name = body.name().trim();
        if (scenarios.nameExists(name, -1)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
        }
        // check everything before copying, so a refused request leaves no half-made scenario behind
        ScenarioSettings settings = null;
        if (body.settings() != null) {
            settings = body.settings().toSettings(source.yearFollowsCurrent()).withName(name);
            checkReferences(settings);
        }
        if (Boolean.TRUE.equals(body.savingsHidden()) && scenarios.groups(source.id()).stream()
                .anyMatch(g -> "SAVINGS".equals(g.kind()) && !scenarios.items(g.id()).isEmpty())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SAVINGS_NOT_EMPTY");
        }
        long id = scenarios.copy(source, name);
        if (settings != null) {
            scenarios.update(id, settings);
        }
        if (body.savingsHidden() != null) {
            scenarios.groups(id).stream().filter(g -> "SAVINGS".equals(g.kind()))
                    .forEach(g -> scenarios.setGroupHidden(g.id(), body.savingsHidden()));
        }
        if (settings != null) {
            fetch.requestCheck(false);
        }
        return Map.of("id", id);
    }

    @PutMapping("/scenarios/{id}")
    public ScenarioRow update(@PathVariable long id,
                              @Valid @RequestBody ScenarioBody body) {
        ScenarioRow current = scenario(id);
        ScenarioSettings settings = body.toSettings(current.yearFollowsCurrent());
        if (current.isBase() && !settings.name().equals(current.name())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BASE_SCENARIO_NAME_FIXED");
        }
        if (scenarios.nameExists(settings.name(), id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
        }
        checkReferences(settings);
        // the ledger holds the emergency fund's amount as soon as it has entries: the saved balance is not editable
        if (settings.emergencyBalance().compareTo(current.emergencyBalance()) != 0 && scenarios.targets(id).stream()
                .anyMatch(t -> t.emergencyFund() && ledger.hasEntries(t.name()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "START_BALANCE_LOCKED");
        }
        scenarios.update(id, settings);
        fetch.requestCheck(false);
        return scenario(id);
    }

    @DeleteMapping("/scenarios/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        ScenarioRow s = scenario(id);
        if (s.isBase()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BASE_SCENARIO_CANNOT_BE_DELETED");
        }
        scenarios.delete(id);
    }

    @PutMapping("/scenarios/{id}/savings-targets")
    public List<TargetRow> replaceTargets(@PathVariable long id,
                                          @RequestBody List<@Valid TargetBody> body) {
        scenario(id);
        body.forEach(t -> checkAccount(t.accountId()));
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
        checkStartBalancesLocked(id, body);
        scenarios.replaceTargets(id, body.stream()
                .map(t -> new TargetRow(0, id, t.name(), t.kind() == null || "PERCENT".equals(t.kind()) ? t.share() : BigDecimal.ZERO,
                        t.emergencyFund(), 0, t.accountId(), t.kind() == null ? "PERCENT" : t.kind(),
                        t.amount() == null ? BigDecimal.ZERO : t.amount(),
                        t.timesPerYear() == null ? 12 : t.timesPerYear(), t.limitAmount(),
                        t.limitMonths(), t.startBalance(),
                        Boolean.TRUE.equals(t.roundingSink()),
                        t.note() == null || t.note().isBlank() ? null : t.note().trim(),
                        "PRIMARY".equals(t.kind()) && Boolean.TRUE.equals(t.essential()))).toList());
        if (scenarios.find(id).map(ScenarioRow::isBase).orElse(false)) {
            ledger.syncStartBalances(); // a new position with a start balance gets its opening entry
        }
        return scenarios.targets(id);
    }

    /**
     * A start balance cannot be changed any more once it was saved (above 0) or the position has ledger entries:
     * from then on the amount only changes through bookings. The emergency fund's start balance follows the
     * scenario's emergency balance until the ledger has entries for it (a saved value alone does not lock it).
     */
    private void checkStartBalancesLocked(long id, List<TargetBody> body) {
        for (TargetRow old : scenarios.targets(id)) {
            boolean saved = old.startBalance() != null && old.startBalance().signum() > 0;
            if (!(saved && !old.emergencyFund() || ledger.hasEntries(old.name()))) {
                continue;
            }
            BigDecimal oldStart = old.startBalance() == null ? BigDecimal.ZERO : old.startBalance();
            body.stream().filter(t -> t.name().trim().equals(old.name())).findFirst().ifPresent(t -> {
                BigDecimal newStart = t.startBalance() == null ? BigDecimal.ZERO : t.startBalance();
                if (newStart.compareTo(oldStart) != 0) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "START_BALANCE_LOCKED");
                }
            });
        }
    }

    // ---- groups ----

    @PostMapping("/scenarios/{id}/groups")
    @ResponseStatus(HttpStatus.CREATED)
    public GroupRow addGroup(@PathVariable long id,
                             @Valid @RequestBody GroupBody body) {
        scenario(id);
        checkSwitch(id, true, body.active());
        formulas.checkName(id, body.name().trim(), null);
        int order = body.sortOrder() != null ? body.sortOrder() : scenarios.nextGroupOrder(id);
        long gid = scenarios.insertGroup(id, body.name().trim(), body.active() == null || body.active(), order);
        return group(gid);
    }

    @PutMapping("/groups/{id}")
    public GroupRow updateGroup(@PathVariable long id,
                                @Valid @RequestBody GroupBody body) {
        GroupRow g = group(id);
        checkSwitch(g.scenarioId(), g.active(), body.active());
        if (!"SAVINGS".equals(g.kind()) && !body.name().trim().equals(g.name())) {
            formulas.checkName(g.scenarioId(), body.name().trim(), new GroupRef(id));
        }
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
        return group(id);
    }

    @DeleteMapping("/groups/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteGroup(@PathVariable long id) {
        GroupRow g = group(id);
        if ("SAVINGS".equals(g.kind())) {
            // the Sparen group always exists; it can only be hidden in the scenario settings
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SAVINGS_GROUP_REQUIRED");
        }
        // its positions go with it: formulas inside the group do not count, those outside that use it or them do
        Set<Long> inside = scenarios.items(id).stream().map(ItemRow::id).collect(Collectors.toSet());
        Set<Ref> deleted = new HashSet<>();
        deleted.add(new GroupRef(id));
        inside.forEach(i -> deleted.add(new ItemRef(i)));
        formulas.checkUnused(g.scenarioId(), deleted, inside);
        scenarios.deleteGroup(id);
    }

    // ---- target shares ----

    /** Sets the target of a group; the Sparen group's target is the savings target. */
    @PutMapping("/groups/{id}/target")
    public ShareTargetRow setGroupTarget(@PathVariable long id, @Valid @RequestBody ShareTargetBody body) {
        group(id);
        scenarios.saveShareTarget(body.toRow(id, null));
        return groupTarget(id);
    }

    /** Removes the target of a group (also the savings target: then the savings are not checked). */
    @DeleteMapping("/groups/{id}/target")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteGroupTarget(@PathVariable long id) {
        group(id);
        scenarios.deleteGroupTarget(id);
    }

    /** Sets the target of a position. Positions inside the Sparen group have none. */
    @PutMapping("/items/{id}/target")
    public ShareTargetRow setItemTarget(@PathVariable long id, @Valid @RequestBody ShareTargetBody body) {
        ItemRow i = item(id);
        GroupRow g = group(i.groupId());
        if ("SAVINGS".equals(g.kind())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "NO_TARGET_IN_SAVINGS");
        }
        scenarios.saveShareTarget(body.toRow(null, id));
        return scenarios.shareTargets(g.scenarioId()).stream().filter(t -> Long.valueOf(id).equals(t.itemId()))
                .findFirst().orElseThrow();
    }

    @DeleteMapping("/items/{id}/target")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteItemTarget(@PathVariable long id) {
        item(id);
        scenarios.deleteItemTarget(id);
    }

    private ShareTargetRow groupTarget(long groupId) {
        return scenarios.shareTargets(group(groupId).scenarioId()).stream()
                .filter(t -> Long.valueOf(groupId).equals(t.groupId())).findFirst().orElseThrow();
    }

    // ---- items ----

    @PostMapping("/groups/{id}/items")
    @ResponseStatus(HttpStatus.CREATED)
    public ItemRow addItem(@PathVariable long id,
                           @Valid @RequestBody ItemBody b) {
        GroupRow g = group(id);
        checkSwitch(g.scenarioId(), true, b.active());
        checkAccount(b.accountId());
        String name = b.name().trim();
        if (!"SAVINGS".equals(g.kind())) {
            formulas.checkName(g.scenarioId(), name, null);
        }
        int times = orElse(b.timesPerYear(), 12);
        String kind = b.kind() == null ? "FIXED" : b.kind();
        String formula = formulas.prepare(g, null, name, b.formula(), times, kind);
        int order = b.sortOrder() != null ? b.sortOrder() : scenarios.nextItemOrder(id);
        long iid = scenarios.insertItem(id, name, formula == null ? b.amount() : BigDecimal.ZERO, times,
                kind, orElse(b.sharedBy(), 1), flag(b.active(), true),
                flag(b.essential(), false), b.note(), order, b.accountId(), b.savingsSlot(), flag(b.free(), false),
                formula);
        return shownItem(iid);
    }

    @PutMapping("/items/{id}")
    public ItemRow updateItem(@PathVariable long id,
                              @Valid @RequestBody ItemBody b) {
        ItemRow i = item(id);
        GroupRow g = group(i.groupId());
        checkSwitch(g.scenarioId(), i.active(), b.active());
        checkAccount(b.accountId());
        String name = b.name().trim();
        if (!"SAVINGS".equals(g.kind()) && !name.equals(i.name())) {
            formulas.checkName(g.scenarioId(), name, new ItemRef(id));
        }
        int times = orElse(b.timesPerYear(), i.timesPerYear());
        String kind = b.kind() == null ? i.kind() : b.kind();
        String formula;
        if (b.formula() == null) {
            // the stored formula stays: renaming and switching cannot make a circle, but it stays monthly
            formula = i.formula();
            if (formula != null) {
                FormulaService.checkMonthly(times, kind);
            }
        } else {
            formula = formulas.prepare(g, id, name, b.formula(), times, kind);
        }
        scenarios.updateItem(id, name, formula == null ? b.amount() : BigDecimal.ZERO, times,
                kind, orElse(b.sharedBy(), i.sharedBy()),
                flag(b.active(), i.active()), flag(b.essential(), i.essential()),
                b.note() == null ? i.note() : b.note(), orElse(b.sortOrder(), i.sortOrder()), b.accountId(),
                b.savingsSlot() == null ? i.savingsSlot() : b.savingsSlot(), flag(b.free(), i.free()), formula);
        return shownItem(id);
    }

    @DeleteMapping("/items/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteItem(@PathVariable long id) {
        ItemRow i = item(id);
        formulas.checkUnused(group(i.groupId()).scenarioId(), Set.of(new ItemRef(id)), Set.of(id));
        scenarios.deleteItem(id);
    }

    // ---- order: each call takes all ids of the list, in their new order ----

    /** All groups except the Sparen group, which always stays last. */
    @PutMapping("/scenarios/{id}/groups/order")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void orderGroups(@PathVariable long id, @RequestBody List<Long> ids) {
        scenario(id);
        NewOrder.checkSameIds(ids, scenarios.groups(id).stream().filter(g -> !"SAVINGS".equals(g.kind()))
                .map(GroupRow::id).toList());
        scenarios.orderGroups(ids);
    }

    @PutMapping("/groups/{id}/items/order")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void orderItems(@PathVariable long id, @RequestBody List<Long> ids) {
        group(id);
        NewOrder.checkSameIds(ids, scenarios.items(id).stream().map(ItemRow::id).toList());
        scenarios.orderItems(ids);
    }

    /** PRIMARY positions stay before FIXED ones and those before PERCENT ones: the order they are paid in. */
    @PutMapping("/scenarios/{id}/savings-targets/order")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void orderTargets(@PathVariable long id, @RequestBody List<Long> ids) {
        scenario(id);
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
    public CalculationService.Calculation calculate(@PathVariable long id) {
        return calculation.calculate(id);
    }

    @GetMapping("/scenarios/{id}/calculation/without-tax")
    public CalculationService.Calculation calculateWithoutTax(@PathVariable long id) {
        return calculation.calculateWithoutTax(id);
    }

    // ---- helpers: 404 for anything that does not exist ----

    private void checkReferences(ScenarioSettings settings) {
        if (settings.employerId() != null && people.findEmployer(settings.employerId()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_EMPLOYER");
        }
        if (settings.municipalityId() != null && people.findMunicipality(settings.municipalityId()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_MUNICIPALITY");
        }
    }

    private ScenarioRow scenario(long id) {
        return scenarios.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }

    private GroupRow group(long id) {
        return scenarios.findGroup(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }

    /** A position as the API shows it: its formula with today's variables. */
    private ItemRow shownItem(long id) {
        ItemRow i = item(id);
        return formulas.budget(group(i.groupId()).scenarioId()).shown(i);
    }

    private ItemRow item(long id) {
        return scenarios.findItem(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }

    /**
     * The base scenario shows what is real: nothing in it can be switched off, only deleted. What was already off
     * can be switched on again.
     */
    private void checkSwitch(long scenarioId, boolean current, Boolean wanted) {
        if (current && Boolean.FALSE.equals(wanted) && scenario(scenarioId).isBase()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BASE_SCENARIO_HAS_NO_SWITCHES");
        }
    }

    /** An account id, if given, must exist. */
    private void checkAccount(Long accountId) {
        if (accountId != null && accounts.find(accountId).isEmpty()) {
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
