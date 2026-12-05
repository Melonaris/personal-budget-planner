package ch.personalbudget.security;

import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Demo mode refuses to start unless the configured hash is one of the demo password, so it can never run with the real
 * settings by mistake. Like {@link PasswordHashStartupCheck} it runs before Flyway, so nothing is touched.
 */
@Component
@ConditionalOnProperty(name = "app.seed-demo", havingValue = "true")
public class DemoPasswordGuard implements FlywayConfigurationCustomizer {

    /** Invented; the hash in application-dev.yml is made from it. */
    public static final String PASSWORD = "demo-Password-2026";

    public DemoPasswordGuard(@Value("${app.auth.password-hash:}") String passwordHash, PasswordEncoder encoder) {
        PasswordHashStartupCheck.validate(passwordHash);
        if (!encoder.matches(PASSWORD, passwordHash.trim())) {
            throw new IllegalStateException("Demo mode refuses to start: APP_PASSWORD_HASH is not a hash of the demo"
                    + " password. Demo mode never runs with real settings; remove the \"dev\" profile or the setting.");
        }
    }

    @Override
    public void customize(FluentConfiguration configuration) {
        // nothing to change, see the class comment
    }
}
