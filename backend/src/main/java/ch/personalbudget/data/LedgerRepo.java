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

/** Entries of the savings ledger. */
@Repository
public class LedgerRepo {

    private static final String COLUMNS = "id, fund, kind, entry_date, amount, note, caught_up";

    private final JdbcClient jdbc;

    public LedgerRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<LedgerEntryRow> entries() {
        return jdbc.sql("select " + COLUMNS + " from ledger_entry order by entry_date, id")
                .query(LedgerEntryRow.class).list();
    }

    public Optional<LedgerEntryRow> find(long id) {
        return jdbc.sql("select " + COLUMNS + " from ledger_entry where id=:id")
                .param("id", id).query(LedgerEntryRow.class).optional();
    }

    /** Date of the first opening balance; empty while the ledger has not been started. */
    public Optional<LocalDate> startedOn() {
        return jdbc.sql("select min(entry_date) from ledger_entry where kind='OPENING'")
                .query(LocalDate.class).optional();
    }

    /** Balance of one fund, or empty if the fund has no entry at all. */
    public Optional<BigDecimal> balance(String fund) {
        return jdbc.sql("select sum(amount) from ledger_entry where fund=:f").param("f", fund)
                .query(BigDecimal.class).optional();
    }

    /** Balance of every fund that has entries. */
    public Map<String, BigDecimal> balances() {
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        jdbc.sql("select fund, sum(amount) as total from ledger_entry group by fund order by min(id)")
                .query((rs, i) -> {
                    result.put(rs.getString("fund"), rs.getBigDecimal("total"));
                    return null;
                }).list();
        return result;
    }

    /** Balance of every fund that has entries up to and including {@code date}. A mutable map. */
    public Map<String, BigDecimal> balancesUntil(LocalDate date) {
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        jdbc.sql("select fund, sum(amount) as total from ledger_entry where entry_date<=:d "
                        + "group by fund order by min(id)").param("d", date).query((rs, i) -> {
                    result.put(rs.getString("fund"), rs.getBigDecimal("total"));
                    return null;
                }).list();
        return result;
    }

    public long insert(String fund, String kind, LocalDate date, BigDecimal amount, String note,
                       boolean caughtUp) {
        return jdbc.sql("""
                insert into ledger_entry (fund, kind, entry_date, amount, note, caught_up)
                values (:f,:k,:d,:a,:n,:c) returning id""").param("f", fund).param("k", kind).param("d", date)
                        .param("a", amount)
                .param("n", note).param("c", caughtUp).query(Long.class).single();
    }

    /** Books a month for one fund unless it is already booked. Returns true if a row was written. */
    public boolean insertMonthly(String fund, LocalDate monthEnd, BigDecimal amount, boolean caughtUp) {
        return jdbc.sql("""
                insert into ledger_entry (fund, kind, entry_date, amount, caught_up)
                values (:f,'MONTHLY',:d,:a,:c) on conflict do nothing""").param("f", fund).param("d", monthEnd)
                        .param("a", amount).param("c", caughtUp)
                .update() > 0;
    }

    public boolean monthBooked(LocalDate monthEnd) {
        return jdbc.sql("select count(*) from ledger_entry where kind='MONTHLY' and entry_date=:d")
                .param("d", monthEnd).query(Long.class).single() > 0;
    }

    public boolean delete(long id) {
        return jdbc.sql("delete from ledger_entry where id=:id").param("id", id)
                .update() > 0;
    }
}
