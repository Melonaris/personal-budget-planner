package ch.personalbudget.data;

import ch.personalbudget.data.Rows.CreditRow;
import ch.personalbudget.data.Rows.DrawRow;
import ch.personalbudget.data.Rows.GroupRow;
import ch.personalbudget.data.Rows.ItemRow;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.ScenarioSettings;
import ch.personalbudget.data.Rows.TargetRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.Collator;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Scenarios with their groups, items and savings targets. Every lookup is scoped to the user. */
@Repository
public class ScenarioRepo {

    private static final String INSERT_SCENARIO = """
            insert into scenario (user_id, name, is_base, employer_id, year, year_follows_current, municipality_id, tax_civil_status,
              tax_denomination, tax_children, tax_partner_income, tax_wealth, safety_margin, homeoffice_days,
              holiday_weeks, savings_threshold, pillar3a_yearly, emergency_months, emergency_balance)
            values (:userId, :name, :isBase, :employerId, :year, :yearFollowsCurrent, :municipalityId, :taxCivilStatus,
              :taxDenomination, :taxChildren, :taxPartnerIncome, :taxWealth, :safetyMargin, :homeofficeDays,
              :holidayWeeks, :savingsThreshold, :pillar3aYearly, :emergencyMonths, :emergencyBalance)
            returning id""";

    private final JdbcClient jdbc;
    private final Clock clock;

    public ScenarioRepo(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    // ---- scenarios ----

    /** The base scenario first, then the others A to Z as in German: case does not matter, Ä sorts with A. */
    public List<ScenarioRow> list(long userId) {
        // sorted here: the order of the database depends on its collation
        Collator german = Collator.getInstance(Locale.GERMAN);
        Comparator<ScenarioRow> order = Comparator.<ScenarioRow, Boolean>comparing(s -> !s.isBase())
                .thenComparing(ScenarioRow::name, german::compare);
        return jdbc.sql("select * from scenario where user_id = :u order by id")
                .param("u", userId).query(ScenarioRow.class).list().stream().map(this::resolveYear)
                .sorted(order).toList();
    }

    public Optional<ScenarioRow> find(long userId, long id) {
        return jdbc.sql("select * from scenario where id = :id and user_id = :u")
                .param("id", id).param("u", userId).query(ScenarioRow.class).optional().map(this::resolveYear);
    }

    public long insert(long userId, boolean base, ScenarioSettings s) {
        record Params(long userId, boolean isBase, String name, Long employerId, int year, boolean yearFollowsCurrent, Long municipalityId,
                      String taxCivilStatus, String taxDenomination, int taxChildren, BigDecimal taxPartnerIncome,
                      BigDecimal taxWealth, BigDecimal safetyMargin, BigDecimal homeofficeDays,
                      BigDecimal holidayWeeks, BigDecimal savingsThreshold, BigDecimal pillar3aYearly,
                      int emergencyMonths, BigDecimal emergencyBalance) {
        }
        var p = new Params(userId, base, s.name(), s.employerId(), s.year(), s.yearFollowsCurrent(), s.municipalityId(),
                s.taxCivilStatus(), s.taxDenomination(), s.taxChildren(), s.taxPartnerIncome(), s.taxWealth(),
                s.safetyMargin(), s.homeofficeDays(), s.holidayWeeks(), s.savingsThreshold(), s.pillar3aYearly(),
                s.emergencyMonths(), s.emergencyBalance());
        return jdbc.sql(INSERT_SCENARIO).paramSource(p).query(Long.class).single();
    }

    public boolean update(long userId, long id, ScenarioSettings s) {
        record Params(long id, long userId, String name, Long employerId, int year, boolean yearFollowsCurrent, Long municipalityId,
                      String taxCivilStatus, String taxDenomination, int taxChildren, BigDecimal taxPartnerIncome,
                      BigDecimal taxWealth, BigDecimal safetyMargin, BigDecimal homeofficeDays,
                      BigDecimal holidayWeeks, BigDecimal savingsThreshold, BigDecimal pillar3aYearly,
                      int emergencyMonths, BigDecimal emergencyBalance) {
        }
        var p = new Params(id, userId, s.name(), s.employerId(), s.year(), s.yearFollowsCurrent(), s.municipalityId(),
                s.taxCivilStatus(), s.taxDenomination(), s.taxChildren(), s.taxPartnerIncome(), s.taxWealth(),
                s.safetyMargin(), s.homeofficeDays(), s.holidayWeeks(), s.savingsThreshold(), s.pillar3aYearly(),
                s.emergencyMonths(), s.emergencyBalance());
        return jdbc.sql("""
                update scenario set name=:name, employer_id=:employerId, year=:year, year_follows_current=:yearFollowsCurrent, municipality_id=:municipalityId,
                  tax_civil_status=:taxCivilStatus, tax_denomination=:taxDenomination, tax_children=:taxChildren,
                  tax_partner_income=:taxPartnerIncome, tax_wealth=:taxWealth, safety_margin=:safetyMargin,
                  homeoffice_days=:homeofficeDays, holiday_weeks=:holidayWeeks, savings_threshold=:savingsThreshold,
                  pillar3a_yearly=:pillar3aYearly, emergency_months=:emergencyMonths,
                  emergency_balance=:emergencyBalance
                where id=:id and user_id=:userId""").paramSource(p).update() > 0;
    }

    /** Deletes a scenario. The base scenario can never be deleted. */
    public boolean delete(long userId, long id) {
        return jdbc.sql("delete from scenario where id=:id and user_id=:u and not is_base")
                .param("id", id).param("u", userId).update() > 0;
    }

    public boolean nameExists(long userId, String name, long exceptId) {
        return jdbc.sql("select count(*) from scenario where user_id=:u and name=:n and id <> :id")
                .param("u", userId).param("n", name).param("id", exceptId).query(Long.class).single() > 0;
    }

    public Optional<ScenarioRow> findBase(long userId) {
        return jdbc.sql("select * from scenario where user_id=:u and is_base").param("u", userId)
                .query(ScenarioRow.class).optional().map(this::resolveYear);
    }

    /** Every scenario that is read carries the year it is calculated with. */
    private ScenarioRow resolveYear(ScenarioRow s) {
        return s.yearFollowsCurrent() ? s.withYear(LocalDate.now(clock).getYear()) : s;
    }

    /** Deep copy: settings, savings targets, groups and items. */
    @Transactional
    public long copy(long userId, ScenarioRow source, String newName) {
        long newId = insert(userId, false, new ScenarioSettings(newName, source.employerId(), source.year(),
                source.yearFollowsCurrent(), source.municipalityId(), source.taxCivilStatus(), source.taxDenomination(), source.taxChildren(),
                source.taxPartnerIncome(), source.taxWealth(), source.safetyMargin(), source.homeofficeDays(),
                source.holidayWeeks(), source.savingsThreshold(), source.pillar3aYearly(),
                source.emergencyMonths(), source.emergencyBalance()));
        for (TargetRow t : targets(source.id())) {
            insertTarget(newId, t, t.sortOrder());
        }
        for (GroupRow g : groups(source.id())) {
            long gid = insertGroup(newId, g.name(), g.active(), g.sortOrder(), g.kind(), g.hidden());
            for (ItemRow i : items(g.id())) {
                insertItem(gid, i.name(), i.amount(), i.timesPerYear(), i.kind(), i.sharedBy(), i.active(),
                        i.essential(), i.note(), i.sortOrder(), i.accountId(), i.savingsSlot(), i.free());
            }
        }
        for (CreditRow c : credits(source.id())) {
            long cid = insertCredit(newId, c);
            for (DrawRow d : draws(c.id())) {
                insertDraw(cid, d.drawDate(), d.amount());
            }
        }
        return newId;
    }

    // ---- credits ----

    public List<CreditRow> credits(long scenarioId) {
        return jdbc.sql("select * from credit where scenario_id=:s order by name, id")
                .param("s", scenarioId).query(CreditRow.class).list();
    }

    public Optional<CreditRow> findCredit(long userId, long id) {
        return jdbc.sql("""
                select c.* from credit c join scenario s on s.id = c.scenario_id
                where c.id=:id and s.user_id=:u""").param("id", id).param("u", userId)
                .query(CreditRow.class).optional();
    }

    public boolean creditNameExists(long scenarioId, String name, long exceptId) {
        return jdbc.sql("select count(*) from credit where scenario_id=:s and name=:n and id <> :id")
                .param("s", scenarioId).param("n", name).param("id", exceptId).query(Long.class).single() > 0;
    }

    public long insertCredit(long scenarioId, CreditRow c) {
        return jdbc.sql("""
                insert into credit (scenario_id, name, yearly_rate, repayment_start, runtime_months, active,
                  auto_activate, essential, account_id)
                values (:s,:n,:r,:d,:m,:a,:aa,:e,:acct) returning id""")
                .param("s", scenarioId).param("n", c.name()).param("r", c.yearlyRate()).param("d", c.repaymentStart())
                .param("m", c.runtimeMonths()).param("a", c.active()).param("aa", c.autoActivate())
                .param("e", c.essential()).param("acct", c.accountId()).query(Long.class).single();
    }

    public void updateCredit(long id, CreditRow c) {
        jdbc.sql("""
                update credit set name=:n, yearly_rate=:r, repayment_start=:d, runtime_months=:m, active=:a,
                  auto_activate=:aa, essential=:e, account_id=:acct where id=:id""")
                .param("n", c.name()).param("r", c.yearlyRate()).param("d", c.repaymentStart())
                .param("m", c.runtimeMonths()).param("a", c.active()).param("aa", c.autoActivate())
                .param("e", c.essential()).param("acct", c.accountId()).param("id", id).update();
    }

    public void deleteCredit(long id) {
        jdbc.sql("delete from credit where id=:id").param("id", id).update();
    }

    public List<DrawRow> draws(long creditId) {
        return jdbc.sql("select * from credit_draw where credit_id=:c order by draw_date, id")
                .param("c", creditId).query(DrawRow.class).list();
    }

    public void insertDraw(long creditId, LocalDate date, BigDecimal amount) {
        jdbc.sql("insert into credit_draw (credit_id, draw_date, amount) values (:c,:d,:a)")
                .param("c", creditId).param("d", date).param("a", amount).update();
    }

    @Transactional
    public void replaceDraws(long creditId, List<DrawRow> draws) {
        jdbc.sql("delete from credit_draw where credit_id=:c").param("c", creditId).update();
        for (DrawRow d : draws) {
            insertDraw(creditId, d.drawDate(), d.amount());
        }
    }

    // ---- savings targets ----

    public List<TargetRow> targets(long scenarioId) {
        return jdbc.sql("select * from savings_target where scenario_id=:s order by sort_order, id")
                .param("s", scenarioId).query(TargetRow.class).list();
    }

    public void insertTarget(long scenarioId, String name, BigDecimal share, boolean emergency, int order,
                             Long accountId) {
        insertTarget(scenarioId, new TargetRow(0, scenarioId, name, share, emergency, order, accountId, "PERCENT",
                BigDecimal.ZERO, 12, null, null, null), order);
    }

    public void insertTarget(long scenarioId, TargetRow t, int order) {
        jdbc.sql("""
                insert into savings_target (scenario_id, name, share, emergency_fund, sort_order, account_id,
                                            kind, amount, times_per_year, limit_amount, limit_months, start_balance)
                values (:s,:n,:sh,:e,:o,:a,:k,:ma,:ty,:la,:lm,:sb)""")
                .param("s", scenarioId).param("n", t.name()).param("sh", t.share()).param("e", t.emergencyFund())
                .param("o", order).param("a", t.accountId()).param("k", t.kind()).param("ma", t.amount()).param("ty", t.timesPerYear())
                .param("la", t.limitAmount()).param("lm", t.limitMonths()).param("sb", t.startBalance()).update();
    }

    @Transactional
    public void replaceTargets(long scenarioId, List<TargetRow> targets) {
        jdbc.sql("delete from savings_target where scenario_id=:s").param("s", scenarioId).update();
        int order = 0;
        for (TargetRow t : targets) {
            insertTarget(scenarioId, t, order++);
        }
    }

    // ---- groups ----

    public List<GroupRow> groups(long scenarioId) {
        return jdbc.sql("select * from budget_group where scenario_id=:s order by (kind = 'SAVINGS'), sort_order, id")
                .param("s", scenarioId).query(GroupRow.class).list();
    }

    public Optional<GroupRow> findGroup(long userId, long id) {
        return jdbc.sql("""
                select g.* from budget_group g join scenario s on s.id = g.scenario_id
                where g.id=:id and s.user_id=:u""").param("id", id).param("u", userId)
                .query(GroupRow.class).optional();
    }

    public long insertGroup(long scenarioId, String name, boolean active, int order) {
        return insertGroup(scenarioId, name, active, order, "NORMAL");
    }

    /** kind: NORMAL or SAVINGS (the Sparen group). */
    public long insertGroup(long scenarioId, String name, boolean active, int order, String kind) {
        return insertGroup(scenarioId, name, active, order, kind, false);
    }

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

    // ---- items ----

    public List<ItemRow> items(long groupId) {
        return jdbc.sql("select * from budget_item where group_id=:g order by sort_order, id")
                .param("g", groupId).query(ItemRow.class).list();
    }

    public Optional<ItemRow> findItem(long userId, long id) {
        return jdbc.sql("""
                select i.* from budget_item i
                  join budget_group g on g.id = i.group_id
                  join scenario s on s.id = g.scenario_id
                where i.id=:id and s.user_id=:u""").param("id", id).param("u", userId)
                .query(ItemRow.class).optional();
    }

    public long insertItem(long groupId, String name, BigDecimal amount, int timesPerYear, String kind, int sharedBy,
                           boolean active, boolean essential, String note, int order, Long accountId) {
        return insertItem(groupId, name, amount, timesPerYear, kind, sharedBy, active, essential, note, order,
                accountId, null, false);
    }

    public long insertItem(long groupId, String name, BigDecimal amount, int timesPerYear, String kind, int sharedBy,
                           boolean active, boolean essential, String note, int order, Long accountId,
                           String savingsSlot, boolean free) {
        return jdbc.sql("""
                insert into budget_item (group_id, name, amount, times_per_year, kind, shared_by, active, essential, note, sort_order, account_id, savings_slot, free)
                values (:g,:n,:a,:t,:k,:sb,:ac,:e,:note,:o,:acct,:slot,:free) returning id""")
                .param("g", groupId).param("n", name).param("a", amount).param("t", timesPerYear).param("k", kind)
                .param("sb", sharedBy).param("ac", active).param("e", essential).param("note", note)
                .param("o", order).param("acct", accountId).param("slot", savingsSlot).param("free", free)
                .query(Long.class).single();
    }

    public boolean updateItem(long id, String name, BigDecimal amount, int timesPerYear, String kind, int sharedBy,
                              boolean active, boolean essential, String note, int order, Long accountId,
                              String savingsSlot, boolean free) {
        return jdbc.sql("""
                update budget_item set name=:n, amount=:a, times_per_year=:t, kind=:k, shared_by=:sb, active=:ac,
                  essential=:e, note=:note, sort_order=:o, account_id=:acct, savings_slot=:slot, free=:free where id=:id""")
                .param("n", name).param("a", amount).param("t", timesPerYear).param("k", kind).param("sb", sharedBy)
                .param("ac", active).param("e", essential).param("note", note).param("o", order).param("acct", accountId)
                .param("slot", savingsSlot).param("free", free).param("id", id)
                .update() > 0;
    }

    public boolean deleteItem(long id) {
        return jdbc.sql("delete from budget_item where id=:id").param("id", id).update() > 0;
    }
}
