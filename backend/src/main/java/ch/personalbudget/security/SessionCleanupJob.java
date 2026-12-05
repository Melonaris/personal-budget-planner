package ch.personalbudget.security;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Deletes expired session rows. They are already rejected on every request; this only tidies up. */
@Component
public class SessionCleanupJob {

    private final AuthService auth;

    public SessionCleanupJob(AuthService auth) {
        this.auth = auth;
    }

    @Scheduled(fixedDelayString = "${app.auth.session-cleanup-interval:PT1H}", initialDelayString = "PT1M")
    public void deleteExpiredSessions() {
        auth.deleteExpired();
    }
}
