package ch.personalbudget.security;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.SessionRepo;
import ch.personalbudget.seed.DemoSeeder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * Password-only login. The password is checked against the bcrypt hash of the setting APP_PASSWORD_HASH (never against
 * the database) and logs in the one user. Failed logins are rate-limited per client address.
 */
@Service
public class AuthService {

    /** Fixed session length from the login; activity does not extend it. */
    public static final Duration SESSION_LENGTH = Duration.ofHours(8);

    public enum Outcome {
        SUCCESS, WRONG_PASSWORD, RATE_LIMITED
    }

    /** The token is only set on success. Never log it. */
    public record LoginResult(Outcome outcome, String token) {
        @Override
        public String toString() {
            return "LoginResult[" + outcome + "]";
        }
    }

    private final String passwordHash;
    private final boolean demoMode;
    private final PasswordEncoder encoder;
    private final PeopleRepo people;
    private final SessionRepo sessions;
    private final LoginRateLimiter rateLimiter;
    private final Clock clock;

    public AuthService(@Value("${app.auth.password-hash:}") String passwordHash,
                       @Value("${app.seed-demo:false}") boolean demoMode,
                       PasswordEncoder encoder, PeopleRepo people, SessionRepo sessions,
                       LoginRateLimiter rateLimiter, Clock clock) {
        this.passwordHash = passwordHash.trim();
        this.demoMode = demoMode;
        this.encoder = encoder;
        this.people = people;
        this.sessions = sessions;
        this.rateLimiter = rateLimiter;
        this.clock = clock;
    }

    /**
     * A login attempt from {@code client} (its address). While the client is blocked, the password is not even checked.
     * On success the session the browser had before ({@code previousToken}, may be null) is deleted.
     */
    public LoginResult attemptLogin(String password, String client, String previousToken) {
        if (!rateLimiter.tryAcquire(client)) {
            return new LoginResult(Outcome.RATE_LIMITED, null);
        }
        if (!encoder.matches(password == null ? "" : password, passwordHash)) {
            return new LoginResult(Outcome.WRONG_PASSWORD, null);
        }
        rateLimiter.recordSuccess(client);
        return new LoginResult(Outcome.SUCCESS, startSession(loginUserId(), previousToken));
    }

    /** A new session for the user; returns its token. The previous session of the browser is replaced. */
    public String startSession(long userId, String previousToken) {
        logout(previousToken);
        String token = SessionTokens.newToken();
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        sessions.insert(SessionTokens.hash(token), userId, now, now.plus(SESSION_LENGTH));
        return token;
    }

    /** The user of a token's session, if it exists and has not expired. */
    public Optional<AppUser> find(String token) {
        return sessions.userOf(SessionTokens.hash(token), clock.instant()).map(AppUser::new);
    }

    /** Deletes the session of the token (no-op if there is none). */
    public void logout(String token) {
        if (token != null && !token.isBlank()) {
            sessions.delete(SessionTokens.hash(token));
        }
    }

    public int deleteExpired() {
        return sessions.deleteExpired(clock.instant());
    }

    /** The user the password belongs to: the only one there is (in demo mode the demo user with data). */
    private long loginUserId() {
        if (demoMode) {
            return people.userId(DemoSeeder.USERNAME).orElseThrow();
        }
        List<Long> ids = people.userIds();
        if (ids.size() != 1) {
            throw new IllegalStateException("The login needs exactly one user, found " + ids.size());
        }
        return ids.getFirst();
    }
}
