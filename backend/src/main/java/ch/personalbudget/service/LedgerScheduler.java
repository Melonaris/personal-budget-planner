package ch.personalbudget.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Books the month-ends: shortly after midnight every day, and once at startup to catch up. */
@Component
public class LedgerScheduler {

    private static final Logger log = LoggerFactory.getLogger(LedgerScheduler.class);

    private final LedgerService ledger;

    public LedgerScheduler(LedgerService ledger) {
        this.ledger = ledger;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void atStartup() {
        bookAll();
    }

    @Scheduled(cron = "0 10 0 * * *")
    public void bookAll() {
        for (long userId : ledger.usersWithLedger()) {
            try {
                ledger.catchUp(userId).ifPresent(code -> log.warn("Ledger booking for user {} not possible: {}", userId, code));
            } catch (RuntimeException e) {
                log.error("Ledger booking for user {} failed", userId, e);
            }
        }
    }
}
