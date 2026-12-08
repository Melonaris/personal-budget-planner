package ch.personalbudget.data;

import ch.personalbudget.calc.Formula;
import ch.personalbudget.data.Rows.GroupRow;
import ch.personalbudget.data.Rows.ItemRow;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.ScenarioSettings;
import ch.personalbudget.data.Rows.ShareTargetRow;
import ch.personalbudget.data.Rows.TargetRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.Collator;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Scenarios with their groups, items and savings targets. */
@Repository
public class ScenarioRepo {

    private static final String INSERT_SCENARIO = """
            insert into scenario (name, is_base, employer_id, year, year_follows_current, municipality_id, tax_civil_status,
              tax_denomination, tax_children, tax_wealth, safety_margin, homeoffice_days,
              holiday_weeks, pillar3a_yearly, emergency_months, emergency_balance)
            values (:name, :isBase, :employerId, :year, :yearFollowsCurrent, :municipalityId, :taxCivilStatus,
              :taxDenomination, :taxChildren, :taxWealth, :safetyMargin, :homeofficeDays,
              :holidayWeeks, :pillar3aYearly, :emergencyMonths, :emergencyBalance)
            returning id""";

    private final JdbcClient jdbc;
    private final Clock clock;

    public ScenarioRepo(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    // ---- scenarios ----

    /** The base scenario first, then the others A to Z as in German: case does not matter, Ä sorts with A. */
    public List<ScenarioRow> list() {
        // sorted here: the order of the database depends on its collation
        Collator german = Collator.getInstance(Locale.GERMAN);
        Comparator<ScenarioRow> order = Comparator.<ScenarioRow, Boolean>comparing(s -> !s.isBase())
                .thenComparing(ScenarioRow::name, german::compare);
        return jdbc.sql("select * from scenario order by id")
                .query(ScenarioRow.class).list().stream().map(this::resolveYear)
                .sorted(order).toList();
    }

    public Optional<ScenarioRow> find(long id) {
        return jdbc.sql("select * from scenario where id = :id")
                .param("id", id).query(ScenarioRow.class).optional().map(this::resolveYear);
    }

    public long insert(boolean base, ScenarioSettings s) {
        record Params(boolean isBase, String name, Long employerId, int year, boolean yearFollowsCurrent, Long municipalityId,
                      String taxCivilStatus, String taxDenomination, int taxChildren,
                      BigDecimal taxWealth, BigDecimal safetyMargin, BigDecimal homeofficeDays,
                      BigDecimal holidayWeeks, BigDecimal pillar3aYearly,
                      int emergencyMonths, BigDecimal emergencyBalance) {
        }
        var p = new Params(base, s.name(), s.employerId(), s.year(), s.yearFollowsCurrent(), s.municipalityId(),
                s.taxCivilStatus(), s.taxDenomination(), s.taxChildren(), s.taxWealth(),
                s.safetyMargin(), s.homeofficeDays(), s.holidayWeeks(), s.pillar3aYearly(),
                s.emergencyMonths(), s.emergencyBalance());
        return jdbc.sql(INSERT_SCENARIO).paramSource(p).query(Long.class).single();
    }

    public boolean update(long id, ScenarioSettings s) {
        record Params(long id, String name, Long employerId, int year, boolean yearFollowsCurrent, Long municipalityId,
                      String taxCivilStatus, String taxDenomination, int taxChildren,
                      BigDecimal taxWealth, BigDecimal safetyMargin, BigDecimal homeofficeDays,
                      BigDecimal holidayWeeks, BigDecimal pillar3aYearly,
                      int emergencyMonths, BigDecimal emergencyBalance) {
        }
        var p = new Params(id, s.name(), s.employerId(), s.year(), s.yearFollowsCurrent(), s.municipalityId(),
                s.taxCivilStatus(), s.taxDenomination(), s.taxChildren(), s.taxWealth(),
                s.safetyMargin(), s.homeofficeDays(), s.holidayWeeks(), s.pillar3aYearly(),
                s.emergencyMonths(), s.emergencyBalance());
        return jdbc.sql("""
                update scenario set name=:name, employer_id=:employerId, year=:year, year_follows_current=:yearFollowsCurrent, municipality_id=:municipalityId,
                  tax_civil_status=:taxCivilStatus, tax_denomination=:taxDenomination, tax_children=:taxChildren,
                  tax_wealth=:taxWealth, safety_margin=:safetyMargin,
                  homeoffice_days=:homeofficeDays, holiday_weeks=:holidayWeeks,
                  pillar3a_yearly=:pillar3aYearly, emergency_months=:emergencyMonths,
                  emergency_balance=:emergencyBalance
                where id=:id""").paramSource(p).update() > 0;
    }

    /** Deletes a scenario. The base scenario can never be deleted. */
    public boolean delete(long id) {
        return jdbc.sql("delete from scenario where id=:id and not is_base")
                .param("id", id).update() > 0;
    }

    public boolean nameExists(String name, long exceptId) {
        return jdbc.sql("select count(*) from scenario where name=:n and id <> :id").param("n", name)
                .param("id", exceptId).query(Long.class).single() > 0;
    }

    public Optional<ScenarioRow> findBase() {
        return jdbc.sql("select * from scenario where is_base")
                .query(ScenarioRow.class).optional().map(this::resolveYear);
    }

    /** Every scenario that is read carries the year it is calculated with. */
    private ScenarioRow resolveYear(ScenarioRow s) {
        return s.yearFollowsCurrent() ? s.withYear(LocalDate.now(clock).getYear()) : s;
    }

    /** Deep copy: settings, savings targets, groups and items. The credits are not copied, only which ones are in it. */
    @Transactional
    public long copy(ScenarioRow source, String newName) {
        long newId = insert(false, new ScenarioSettings(newName, source.employerId(), source.year(),
                source.yearFollowsCurrent(), source.municipalityId(), source.taxCivilStatus(), source.taxDenomination(), source.taxChildren(),
                source.taxWealth(), source.safetyMargin(), source.homeofficeDays(),
                source.holidayWeeks(), source.pillar3aYearly(),
                source.emergencyMonths(), source.emergencyBalance()));
        for (TargetRow t : targets(source.id())) {
            insertTarget(newId, t, t.sortOrder());
        }
        // formulas point at groups and positions by id: the copy's point at the copy's own
        Map<Long, Long> groupIds = new HashMap<>();
        Map<Long, Long> itemIds = new HashMap<>();
        Map<Long, String> formulas = new HashMap<>();
        for (GroupRow g : groups(source.id())) {
            long gid = insertGroup(newId, g.name(), g.active(), g.sortOrder(), g.kind(), g.hidden());
            groupIds.put(g.id(), gid);
            for (ItemRow i : items(g.id())) {
                long iid = insertItem(gid, i.name(), i.amount(), i.timesPerYear(), i.kind(), i.sharedBy(), i.active(),
                        i.essential(), i.note(), i.sortOrder(), i.accountId(), i.savingsSlot(), i.free(), null);
                itemIds.put(i.id(), iid);
                if (i.formula() != null) {
                    formulas.put(iid, i.formula());
                }
            }
        }
        formulas.forEach((iid, stored) -> setFormula(iid, Formula.stored(stored).remap(groupIds, itemIds).stored()));
        for (ShareTargetRow t : shareTargets(source.id())) {
            Long gid = t.groupId() == null ? null : groupIds.get(t.groupId());
            Long iid = t.itemId() == null ? null : itemIds.get(t.itemId());
            saveShareTarget(new ShareTargetRow(0, gid, iid, t.percent(), t.base(), t.mode(), t.pill()));
        }
        jdbc.sql("""
                insert into scenario_credit (scenario_id, credit_id, active)
                select :n, credit_id, active from scenario_credit where scenario_id=:s""")
                .param("n", newId).param("s", source.id()).update();
        return newId;
    }

    // ---- savings targets ----

    public List<TargetRow> targets(long scenarioId) {
        return jdbc.sql("select * from savings_target where scenario_id=:s order by sort_order, id")
                .param("s", scenarioId).query(TargetRow.class).list();
    }

    public void insertTarget(long scenarioId, String name, BigDecimal share, boolean emergency, int order,
                             Long accountId) {
        insertTarget(scenarioId, new TargetRow(0, scenarioId, name, share, emergency, order, accountId, "PERCENT",
                BigDecimal.ZERO, 12, null, null, null, false, null, false), order);
    }

    public void insertTarget(long scenarioId, TargetRow t, int order) {
        jdbc.sql("""
                insert into savings_target (scenario_id, name, share, emergency_fund, sort_order, account_id,
                                            kind, amount, times_per_year, limit_amount, limit_months, start_balance,
                                            rounding_sink, note, essential)
                values (:s,:n,:sh,:e,:o,:a,:k,:ma,:ty,:la,:lm,:sb,:rs,:nt,:es)""")
                .param("s", scenarioId).param("n", t.name()).param("sh", t.share()).param("e", t.emergencyFund())
                .param("o", order).param("a", t.accountId()).param("k", t.kind()).param("ma", t.amount()).param("ty", t.timesPerYear())
                .param("la", t.limitAmount()).param("lm", t.limitMonths()).param("sb", t.startBalance())
                .param("rs", t.roundingSink()).param("nt", t.note()).param("es", t.essential()).update();
    }

    @Transactional
    public void replaceTargets(long scenarioId, List<TargetRow> targets) {
        jdbc.sql("delete from savings_target where scenario_id=:s").param("s", scenarioId).update();
        int order = 0;
        for (TargetRow t : targets) {
            insertTarget(scenarioId, t, order++);
        }
    }

    // ---- order ----

    /** The position in the list becomes the sort order. The caller checks that the ids belong together. */
    @Transactional
    public void orderGroups(List<Long> ids) {
        order("budget_group", ids);
    }

    @Transactional
    public void orderItems(List<Long> ids) {
        order("budget_item", ids);
    }

    @Transactional
    public void orderTargets(List<Long> ids) {
        order("savings_target", ids);
    }

    private void order(String table, List<Long> ids) {
        for (int i = 0; i < ids.size(); i++) {
            jdbc.sql("update " + table + " set sort_order=:o where id=:id").param("o", i).param("id", ids.get(i))
                    .update();
        }
    }

    /** Sort order that puts a new group below the others (the Sparen group stays last anyway). */
    public int nextGroupOrder(long scenarioId) {
        return jdbc.sql("select coalesce(max(sort_order) + 1, 0) from budget_group where scenario_id=:s and kind='NORMAL'")
                .param("s", scenarioId).query(Integer.class).single();
    }

    public int nextItemOrder(long groupId) {
        return jdbc.sql("select coalesce(max(sort_order) + 1, 0) from budget_item where group_id=:g")
                .param("g", groupId).query(Integer.class).single();
    }

    // ---- groups ----

    public List<GroupRow> groups(long scenarioId) {
        return jdbc.sql("select * from budget_group where scenario_id=:s order by (kind = 'SAVINGS'), sort_order, id")
                .param("s", scenarioId).query(GroupRow.class).list();
    }

    public Optional<GroupRow> findGroup(long id) {
        return jdbc.sql("select * from budget_group where id=:id").param("id", id)
                .query(GroupRow.class).optional();
    }

    public long insertGroup(long scenarioId, String name, boolean active, int order) {
        return insertGroup(scenarioId, name, active, order, "NORMAL");
    }

    /** kind: NORMAL or SAVINGS (the Sparen group). A new Sparen group starts with the default savings target. */
    public long insertGroup(long scenarioId, String name, boolean active, int order, String kind) {
        long id = insertGroup(scenarioId, name, active, order, kind, false);
        if ("SAVINGS".equals(kind)) {
            saveShareTarget(defaultSavingsTarget(id));
        }
        return id;
    }

    /** Without a target: copies bring their own. */

    public long insertGroup(long scenarioId, String name, boolean active, int order, String kind, boolean hidden) {
        return jdbc.sql("insert into budget_group (scenario_id, name, active, sort_order, kind, hidden) values (:s,:n,:a,:o,:k,:h) returning id")
                .param("s", scenarioId).param("n", name).param("a", active).param("o", order).param("k", kind)
                .param("h", hidden).query(Long.class).single();
    }

    public boolean updateGroup(long id, String name, boolean active, int order) {
        return jdbc.sql("update budget_group set name=:n, active=:a, sort_order=:o where id=:id")
                .param("n", name).param("a", active).param("o", order).param("id", id).update() > 0;
    }

    public void setGroupHidden(long id, boolean hidden) {
        jdbc.sql("update budget_group set hidden=:h where id=:id").param("h", hidden).param("id", id).update();
    }

    public boolean deleteGroup(long id) {
        return jdbc.sql("delete from budget_group where id=:id").param("id", id).update() > 0;
    }

    // ---- target shares ----

    /** The savings target of a new Sparen group: at least 20 % of net after taxes, pill always shown. */
    public static ShareTargetRow defaultSavingsTarget(long groupId) {
        return new ShareTargetRow(0, groupId, null, 20, "NET_AFTER_TAX", "AT_LEAST", "ALWAYS");
    }

    /** The targets of all groups and positions of a scenario. */
    public List<ShareTargetRow> shareTargets(long scenarioId) {
        return jdbc.sql("""
                select t.* from share_target t
                left join budget_item i on i.id = t.item_id
                join budget_group g on g.id = coalesce(t.group_id, i.group_id)
                where g.scenario_id = :s order by t.id""")
                .param("s", scenarioId).query(ShareTargetRow.class).list();
    }

    /** Sets the target of its group or position, replacing the one it had. */
    @Transactional
    public void saveShareTarget(ShareTargetRow t) {
        if (t.groupId() != null) {
            deleteGroupTarget(t.groupId());
        } else {
            deleteItemTarget(t.itemId());
        }
        jdbc.sql("insert into share_target (group_id, item_id, percent, base, mode, pill) values (:g,:i,:p,:b,:m,:pi)")
                .param("g", t.groupId()).param("i", t.itemId()).param("p", t.percent()).param("b", t.base())
                .param("m", t.mode()).param("pi", t.pill()).update();
    }

    public void deleteGroupTarget(long groupId) {
        jdbc.sql("delete from share_target where group_id=:g").param("g", groupId).update();
    }

    public void deleteItemTarget(long itemId) {
        jdbc.sql("delete from share_target where item_id=:i").param("i", itemId).update();
    }

    // ---- items ----

    public List<ItemRow> items(long groupId) {
        return jdbc.sql("select * from budget_item where group_id=:g order by sort_order, id")
                .param("g", groupId).query(ItemRow.class).list();
    }

    public Optional<ItemRow> findItem(long id) {
        return jdbc.sql("select * from budget_item where id=:id").param("id", id)
                .query(ItemRow.class).optional();
    }

    public long insertItem(long groupId, String name, BigDecimal amount, int timesPerYear, String kind, int sharedBy,
                           boolean active, boolean essential, String note, int order, Long accountId) {
        return insertItem(groupId, name, amount, timesPerYear, kind, sharedBy, active, essential, note, order,
                accountId, null, false, null);
    }

    public long insertItem(long groupId, String name, BigDecimal amount, int timesPerYear, String kind, int sharedBy,
                           boolean active, boolean essential, String note, int order, Long accountId,
                           String savingsSlot, boolean free, String formula) {
        return jdbc.sql("""
                insert into budget_item (group_id, name, amount, times_per_year, kind, shared_by, active, essential, note, sort_order, account_id, savings_slot, free, formula)
                values (:g,:n,:a,:t,:k,:sb,:ac,:e,:note,:o,:acct,:slot,:free,:f) returning id""")
                .param("g", groupId).param("n", name).param("a", amount).param("t", timesPerYear).param("k", kind)
                .param("sb", sharedBy).param("ac", active).param("e", essential).param("note", note)
                .param("o", order).param("acct", accountId).param("slot", savingsSlot).param("free", free)
                .param("f", formula).query(Long.class).single();
    }

    public boolean updateItem(long id, String name, BigDecimal amount, int timesPerYear, String kind, int sharedBy,
                              boolean active, boolean essential, String note, int order, Long accountId,
                              String savingsSlot, boolean free, String formula) {
        return jdbc.sql("""
                update budget_item set name=:n, amount=:a, times_per_year=:t, kind=:k, shared_by=:sb, active=:ac,
                  essential=:e, note=:note, sort_order=:o, account_id=:acct, savings_slot=:slot, free=:free,
                  formula=:f where id=:id""")
                .param("n", name).param("a", amount).param("t", timesPerYear).param("k", kind).param("sb", sharedBy)
                .param("ac", active).param("e", essential).param("note", note).param("o", order).param("acct", accountId)
                .param("slot", savingsSlot).param("free", free).param("f", formula).param("id", id)
                .update() > 0;
    }

    /** formula in its stored form, or null for a plain amount. */
    public void setFormula(long id, String formula) {
        jdbc.sql("update budget_item set formula=:f where id=:id").param("f", formula).param("id", id).update();
    }

    public boolean deleteItem(long id) {
        return jdbc.sql("delete from budget_item where id=:id").param("id", id).update() > 0;
    }
}
