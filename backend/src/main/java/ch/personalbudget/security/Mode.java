package ch.personalbudget.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

/**
 * The session's mode at the SSO service: which of the two passwords was typed. budget shows the same data in both;
 * nginx serves the full frontend build to a full session. A feature only full mode may have must check
 * {@code Mode.of(...) == FULL} here in the backend and answer 404 otherwise: hiding it in the frontend is not enough.
 */
public enum Mode {
    NORMAL, FULL;

    public static final String NORMAL_ROLE = "ROLE_NORMAL";
    public static final String FULL_ROLE = "ROLE_FULL";

    /** FULL only with the full role; anything else (no login, an unexpected authority) counts as NORMAL. */
    public static Mode of(Authentication authentication) {
        if (authentication == null) {
            return NORMAL;
        }
        for (GrantedAuthority a : authentication.getAuthorities()) {
            if (FULL_ROLE.equals(a.getAuthority())) {
                return FULL;
            }
        }
        return NORMAL;
    }

    /** The authority a login in this mode gets. */
    public String role() {
        return this == FULL ? FULL_ROLE : NORMAL_ROLE;
    }
}
