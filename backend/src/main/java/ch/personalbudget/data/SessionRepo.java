package ch.personalbudget.data;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

/** Login sessions, keyed by the SHA-256 of the cookie's token. */
@Repository
public class SessionRepo {

    private final JdbcClient jdbc;

    public SessionRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(String tokenHash, long userId, Instant createdAt, Instant expiresAt) {
        jdbc.sql("insert into auth_session (token_hash, user_id, created_at, expires_at) values (:t,:u,:c,:e)")
                .param("t", tokenHash).param("u", userId).param("c", utc(createdAt)).param("e", utc(expiresAt))
                .update();
    }

    /** The user of the session, unless there is none or it has expired at {@code now}. */
    public Optional<Long> userOf(String tokenHash, Instant now) {
        return jdbc.sql("select user_id from auth_session where token_hash=:t and expires_at > :now")
                .param("t", tokenHash).param("now", utc(now)).query(Long.class).optional();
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
