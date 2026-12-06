package ch.personalbudget.tax;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** The arithmetic of the request limit and of the "starts in about..." estimates. No database, no clock. */
final class QueueForecast {

    private QueueForecast() {
    }

    /**
     * How long a request at {@code at} has to wait so that no more than {@code perHour} requests fall into the hour
     * before it. {@code recent} are the earlier requests, oldest first.
     */
    static Duration waitFor(List<Instant> recent, int perHour, Instant at) {
        Instant from = at.minus(RequestBudget.WINDOW);
        List<Instant> inWindow = recent.stream().filter(t -> t.isAfter(from)).toList();
        if (inWindow.size() < perHour) {
            return Duration.ZERO;
        }
        // the request that is perHour places back must be an hour old first
        Instant free = inWindow.get(inWindow.size() - perHour).plus(RequestBudget.WINDOW);
        return free.isAfter(at) ? Duration.between(at, free) : Duration.ZERO;
    }

    /**
     * When {@code requests} more requests have gone out, one every {@code perRequest}, after {@code notBefore}, and
     * never more than {@code perHour} in an hour counted from the requests that already happened.
     * With no requests the answer is the moment the queue can start.
     */
    static Instant finish(List<Instant> recent, int perHour, Duration perRequest, Instant now, Instant notBefore,
                          int requests) {
        List<Instant> sent = new ArrayList<>(recent);
        Instant t = notBefore.isAfter(now) ? notBefore : now;
        for (int i = 0; i < requests; i++) {
            t = t.plus(perRequest);
            t = t.plus(waitFor(sent, perHour, t));
            sent.add(t);
        }
        return t;
    }
}
