package ch.personalbudget.security;

import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * Refuses to start when the password hash is missing or is not a bcrypt hash. It is also a Flyway customizer (one that
 * changes nothing): Flyway waits for it, so a wrong setting stops the start before a migration touches the database.
 * Messages name the setting only, never its value (somebody may have put a password there).
 */
@Component
public class PasswordHashStartupCheck implements FlywayConfigurationCustomizer {

    private static final Pattern BCRYPT = Pattern.compile("^[$]2[aby][$](0[4-9]|[12][0-9]|3[01])[$][./A-Za-z0-9]{53}$");
    private static final Logger log = LoggerFactory.getLogger(PasswordHashStartupCheck.class);

    public PasswordHashStartupCheck(@Value("${app.auth.password-hash:}") String passwordHash, Environment env) {
        validate(passwordHash);
        if (!env.getProperty("APP_ADMIN_PASSWORD", "").isEmpty()) {
            log.warn("APP_ADMIN_PASSWORD is set but no longer used. Remove it from your settings.");
        }
    }

    static void validate(String value) {
        String hint = " Create one with the \"hash-password\" command, and put it in single quotes in a .env file"
                + " (it contains $ characters).";
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("APP_PASSWORD_HASH is missing." + hint);
        }
        if (!BCRYPT.matcher(value.trim()).matches()) {
            throw new IllegalStateException("APP_PASSWORD_HASH is not a valid bcrypt hash." + hint);
        }
    }

    @Override
    public void customize(FluentConfiguration configuration) {
        // nothing to change: being a customizer only makes Flyway wait for the check in the constructor
    }
}
