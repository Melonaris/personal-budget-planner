package ch.personalbudget.tax;

import java.time.Duration;

/**
 * Pause between two requests to the ESTV. Starts at the base delay (5 s), doubles after "too many requests"
 * (at least as long as the service asked for, never more than the cap) and goes back to the base delay
 * after a number of good requests in a row.
 */
public class FetchThrottle {

    private final Duration base;
    private final Duration cap;
    private final int successesToReset;
    private Duration current;
    private int successes;

    public FetchThrottle(Duration base, Duration cap, int successesToReset) {
        this.base = base;
        this.cap = cap;
        this.successesToReset = successesToReset;
        this.current = base;
    }

    public synchronized Duration delay() {
        return current;
    }

    /** Service said "too many requests". retryAfter may be zero. */
    public synchronized void tooManyRequests(Duration retryAfter) {
        successes = 0;
        Duration doubled = current.multipliedBy(2);
        Duration next = doubled.compareTo(retryAfter) >= 0 ? doubled : retryAfter;
        current = next.compareTo(cap) > 0 ? cap : next;
    }

    public synchronized void success() {
        if (current.equals(base)) {
            return;
        }
        if (++successes >= successesToReset) {
            current = base;
            successes = 0;
        }
    }
}
