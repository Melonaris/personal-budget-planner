package ch.personalbudget.data;

import ch.personalbudget.data.Rows.AccountRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/** Bank accounts. */
@Repository
public class AccountRepo {

    private final JdbcClient jdbc;

    public AccountRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<AccountRow> list() {
        return jdbc.sql("select * from account order by sort_order, name, id")
                .query(AccountRow.class).list();
    }

    public Optional<AccountRow> find(long id) {
        return jdbc.sql("select * from account where id=:id").param("id", id)
                .query(AccountRow.class).optional();
    }

    public boolean nameExists(String name, long exceptId) {
        return jdbc.sql("select count(*) from account where name=:n and id <> :id").param("n", name)
                .param("id", exceptId).query(Long.class).single() > 0;
    }

    public long insert(String name, String bank) {
        // a new account goes below the others
        return jdbc.sql("""
                insert into account (name, bank, sort_order)
                select :n, :b, coalesce(max(sort_order) + 1, 0) from account
                returning id""").param("n", name).param("b", bank).query(Long.class).single();
    }

    public boolean update(long id, String name, String bank) {
        return jdbc.sql("update account set name=:n, bank=:b where id=:id")
                .param("n", name).param("b", bank).param("id", id).update() > 0;
    }

    /** The position in the list becomes the sort order. */
    @Transactional
    public void order(List<Long> ids) {
        for (int i = 0; i < ids.size(); i++) {
            jdbc.sql("update account set sort_order=:o where id=:id")
                    .param("o", i).param("id", ids.get(i)).update();
        }
    }

    public boolean delete(long id) {
        return jdbc.sql("delete from account where id=:id").param("id", id)
                .update() > 0;
    }
}
