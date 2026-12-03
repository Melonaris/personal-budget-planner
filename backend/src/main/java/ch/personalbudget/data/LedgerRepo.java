package ch.personalbudget.data;

import ch.personalbudget.data.Rows.LedgerEntryRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Entries of the savings ledger. Every lookup is scoped to the user. */
@Repository
public class LedgerRepo {

    private static final String COLUMNS = "id, user_id, fund, kind, entry_date, amount, note, caught_up";

    private final JdbcClient jdbc;

    public LedgerRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<LedgerEntryRow> entries(long userId) {
        return jdbc.sql("select " + COLUMNS + " from ledger_entry where user_id=:u order by entry_date, id")
                .param("u", userId).query(LedgerEntryRow.class).list();
    }

    public Optional<LedgerEntryRow> find(long userId, long id) {
        return jdbc.sql("select " + COLUMNS + " from ledger_entry where id=:id and user_id=:u")
                .param("id", id).param("u", userId).query(LedgerEntryRow.class).optional();
    }

    /** Date of the first opening balance; empty while the ledger has not been started. */
    public Optional<LocalDate> startedOn(long userId) {
        return jdbc.sql("select min(entry_date) from ledger_entry where user_id=:u and kind='OPENING'")
                .param("u", userId).query(LocalDate.class).optional();
    }

    /** Balance of one fund, or empty if the fund has no entry at all. */
    public Optional<BigDecimal> balance(long userId, String fund) {
        return jdbc.sql("select sum(amount) from ledger_entry where user_id=:u and fund=:f")
                .param("u", userId).param("f", fund).query(BigDecimal.class).optional();
    }

    /** Balance of every fund that has entries. */
    public Map<String, BigDecimal> balances(long userId) {
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        jdbc.sql("select fund, sum(amount) as total from ledger_entry where user_id=:u group by fund order by min(id)")
                .param("u", userId).query((rs, i) -> {
                    result.put(rs.getString("fund"), rs.getBigDecimal("total"));
                    return null;
                }).list();
        return result;
    }

    /** Balance of every fund that has entries up to and including {@code date}. A mutable map. */
    public Map<String, BigDecimal> balancesUntil(long userId, LocalDate date) {
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        jdbc.sql("select fund, sum(amount) as total from ledger_entry where user_id=:u and entry_date<=:d "
                        + "group by fund order by min(id)")
                .param("u", userId).param("d", date).query((rs, i) -> {
                    result.put(rs.getString("fund"), rs.getBigDecimal("total"));
                    return null;
                }).list();
        return result;
    }

    public long insert(long userId, String fund, String kind, LocalDate date, BigDecimal amount, String note,
                       boolean caughtUp) {
        return jdbc.sql("""
                insert into ledger_entry (user_id, fund, kind, entry_date, amount, note, caught_up)
                values (:u,:f,:k,:d,:a,:n,:c) returning id""")
                .param("u", userId).param("f", fund).param("k", kind).param("d", date).param("a", amount)
                .param("n", note).param("c", caughtUp).query(Long.class).single();
    }

    /** Books a month for one fund unless it is already booked. Returns true if a row was written. */
    public boolean insertMonthly(long userId, String fund, LocalDate monthEnd, BigDecimal amount, boolean caughtUp) {
        return jdbc.sql("""
                insert into ledger_entry (user_id, fund, kind, entry_date, amount, caught_up)
                values (:u,:f,'MONTHLY',:d,:a,:c) on conflict do nothing""")
                .param("u", userId).param("f", fund).param("d", monthEnd).param("a", amount).param("c", caughtUp)
                .update() > 0;
    }

    public boolean monthBooked(long userId, LocalDate monthEnd) {
        return jdbc.sql("select count(*) from ledger_entry where user_id=:u and kind='MONTHLY' and entry_date=:d")
                .param("u", userId).param("d", monthEnd).query(Long.class).single() > 0;
    }

    public boolean delete(long userId, long id) {
        return jdbc.sql("delete from ledger_entry where id=:id and user_id=:u").param("id", id).param("u", userId)
                .update() > 0;
    }

    /** Users that have started a ledger (for the nightly booking). */
    public List<Long> usersWithLedger() {
        return jdbc.sql("select distinct user_id from ledger_entry where kind='OPENING'").query(Long.class).list();
    }
}
