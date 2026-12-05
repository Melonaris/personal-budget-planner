package ch.personalbudget.data;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/** Login sessions, keyed by the SHA-256 of the cookie's token. */
@Repository
public class SessionRepo {

    private final JdbcClient jdbc;

    public SessionRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(String tokenHash, Instant createdAt, Instant expiresAt) {
        jdbc.sql("insert into auth_session (token_hash, created_at, expires_at) values (:t,:c,:e)")
                .param("t", tokenHash).param("c", utc(createdAt)).param("e", utc(expiresAt)).update();
    }

    /** Whether there is a session that has not expired at {@code now}. */
    public boolean isValid(String tokenHash, Instant now) {
        return jdbc.sql("select count(*) from auth_session where token_hash=:t and expires_at > :now")
                .param("t", tokenHash).param("now", utc(now)).query(Long.class).single() > 0;
    }

    public void delete(String tokenHash) {
        jdbc.sql("delete from auth_session where token_hash=:t").param("t", tokenHash).update();
    }

    public int deleteExpired(Instant now) {
        return jdbc.sql("delete from auth_session where expires_at <= :now").param("now", utc(now)).update();
    }

    private static OffsetDateTime utc(Instant at) {
        return OffsetDateTime.ofInstant(at, ZoneOffset.UTC);
    }
}
