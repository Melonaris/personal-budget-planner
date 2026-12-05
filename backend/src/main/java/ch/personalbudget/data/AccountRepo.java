package ch.personalbudget.data;

import ch.personalbudget.data.Rows.AccountRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/** Bank accounts of a user. Every lookup is scoped to the user. */
@Repository
public class AccountRepo {

    private final JdbcClient jdbc;

    public AccountRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<AccountRow> list(long userId) {
        return jdbc.sql("select * from account where user_id=:u order by sort_order, name, id").param("u", userId)
                .query(AccountRow.class).list();
    }

    public Optional<AccountRow> find(long userId, long id) {
        return jdbc.sql("select * from account where id=:id and user_id=:u").param("id", id).param("u", userId)
                .query(AccountRow.class).optional();
    }

    public boolean nameExists(long userId, String name, long exceptId) {
        return jdbc.sql("select count(*) from account where user_id=:u and name=:n and id <> :id")
                .param("u", userId).param("n", name).param("id", exceptId).query(Long.class).single() > 0;
    }

    public long insert(long userId, String name, String bank) {
        // a new account goes below the others
        return jdbc.sql("""
                insert into account (user_id, name, bank, sort_order)
                select :u, :n, :b, coalesce(max(sort_order) + 1, 0) from account where user_id=:u
                returning id""")
                .param("u", userId).param("n", name).param("b", bank).query(Long.class).single();
    }

    public boolean update(long userId, long id, String name, String bank) {
        return jdbc.sql("update account set name=:n, bank=:b where id=:id and user_id=:u")
                .param("n", name).param("b", bank).param("id", id).param("u", userId).update() > 0;
    }

    /** The position in the list becomes the sort order. */
    @Transactional
    public void order(long userId, List<Long> ids) {
        for (int i = 0; i < ids.size(); i++) {
            jdbc.sql("update account set sort_order=:o where id=:id and user_id=:u")
                    .param("o", i).param("id", ids.get(i)).param("u", userId).update();
        }
    }

    public boolean delete(long userId, long id) {
        return jdbc.sql("delete from account where id=:id and user_id=:u").param("id", id).param("u", userId)
                .update() > 0;
    }
}
