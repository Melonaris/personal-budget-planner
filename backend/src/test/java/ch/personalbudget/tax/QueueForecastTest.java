package ch.personalbudget.tax;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class QueueForecastTest {

    private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");

    private static List<Instant> minutesAgo(int... minutes) {
        List<Instant> list = new ArrayList<>();
        for (int m : minutes) {
            list.add(NOW.minus(Duration.ofMinutes(m)));
        }
        return list;
    }

    @Test
    void underTheLimitNothingWaits() {
        assertThat(QueueForecast.waitFor(minutesAgo(50, 40), 3, NOW)).isEqualTo(Duration.ZERO);
    }

    @Test
    void atTheLimitTheOldestRequestOfTheHourDecides() {
        // 50, 40, 10 minutes ago, limit 3: the next one may go when the one from 50 minutes ago is an hour old
        assertThat(QueueForecast.waitFor(minutesAgo(50, 40, 10), 3, NOW)).isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    void requestsOlderThanAnHourDoNotCount() {
        assertThat(QueueForecast.waitFor(minutesAgo(120, 90, 61), 3, NOW)).isEqualTo(Duration.ZERO);
    }

    @Test
    void finishCountsEveryRequestWithItsPause() {
        Instant done = QueueForecast.finish(List.of(), 61, Duration.ofSeconds(6), NOW, NOW, 10);
        assertThat(done).isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void withoutRequestsTheQueueStartsAtOnceOrAfterThePause() {
        assertThat(QueueForecast.finish(List.of(), 61, Duration.ofSeconds(6), NOW, NOW, 0)).isEqualTo(NOW);
        assertThat(QueueForecast.finish(List.of(), 61, Duration.ofSeconds(6), NOW, NOW.plusSeconds(90), 0))
                .isEqualTo(NOW.plusSeconds(90));
    }

    @Test
    void theLimitPerHourStretchesTheEstimate() {
        // limit 2 per hour, one request 30 minutes ago: the first new one fits, the next two wait for the hour
        Instant done = QueueForecast.finish(minutesAgo(30), 2, Duration.ofSeconds(6), NOW, NOW, 3);
        // request 1 at +6 s; request 2 must wait until the old one is an hour old (30 minutes from NOW);
        // request 3 until the one of request 1 is an hour old
        assertThat(done).isEqualTo(NOW.plusSeconds(6).plus(Duration.ofHours(1)));
    }
}
