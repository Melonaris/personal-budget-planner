package ch.personalbudget;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

@SpringBootApplication
@EnableScheduling
public class PersonalBudgetApplication {
    public static void main(String[] args) {
        SpringApplication.run(PersonalBudgetApplication.class, args);
    }

    /** Injected wherever "today" matters, so tests can fix the date. */
    @Bean
    Clock clock() {
        return Clock.systemDefaultZone();
    }
}
