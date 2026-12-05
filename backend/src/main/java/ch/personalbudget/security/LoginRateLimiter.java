package ch.personalbudget.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory login rate limit: at most {@code maxFailures} failed logins per client address within {@code window}.
 * While a client is blocked, its attempts are refused without checking the password. A successful login clears the
 * client's failures. An attempt is counted when it starts, so parallel attempts cannot get past the limit.
 */
@Component
public class LoginRateLimiter {

    private final int maxFailures;
    private final Duration window;
    private final Clock clock;
    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();

    public LoginRateLimiter(@Value("${app.auth.login-max-failures:5}") int maxFailures,
                            @Value("${app.auth.login-failure-window:1m}") Duration window, Clock clock) {
        this.maxFailures = maxFailures;
        this.window = window;
        this.clock = clock;
    }

    /** Counts an attempt of this client and says whether it may check the password. */
    public boolean tryAcquire(String client) {
        boolean[] allowed = new boolean[1];
        attempts.compute(client, (key, list) -> {
            Deque<Instant> times = list == null ? new ArrayDeque<>() : list;
            Instant now = clock.instant();
            Instant cutoff = now.minus(window);
            while (!times.isEmpty() && !times.peekFirst().isAfter(cutoff)) {
                times.removeFirst();
            }
            if (times.size() < maxFailures) {
                times.addLast(now);
                allowed[0] = true;
            }
            return times;
        });
        return allowed[0];
    }

    public void recordSuccess(String client) {
        attempts.remove(client);
    }

    /** Forgets all failures (for tests). */
    public void reset() {
        attempts.clear();
    }
}
