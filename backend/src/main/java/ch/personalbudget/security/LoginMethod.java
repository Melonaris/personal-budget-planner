package ch.personalbudget.security;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;

/**
 * How a request becomes logged in. The release build has exactly one: the SSO service's token ({@link SsoConfig}). The
 * dev build (-Pdev, src/dev) adds its own login for app.sso.enabled=false. Either one gives {@link Mode#NORMAL_ROLE} or
 * {@link Mode#FULL_ROLE}; nothing else gets in.
 */
public interface LoginMethod {

    /** Adds this method's filter. */
    void apply(HttpSecurity http) throws Exception;

    /** Paths open without a login, besides the health check. */
    default String[] openPaths() {
        return new String[0];
    }
}
