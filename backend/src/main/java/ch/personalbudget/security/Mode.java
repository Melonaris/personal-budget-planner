package ch.personalbudget.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

/**
 * The session's mode at the SSO service: which of the two passwords was typed. budget shows the same data in both;
 * nginx serves the full frontend build to a full session. A feature only full mode may have must check
 * {@code Mode.of(...) == FULL} here in the backend and answer 404 otherwise: hiding it in the frontend is not enough.
 */
public enum Mode {
    NORMAL("1c0dda25"), FULL("f61ec73f");

    /** The header on every answer to a logged-in request: the id of the frontend build that fits the session. */
    public static final String BUILD_HEADER = "X-Build";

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

    private final String buildId;

    Mode(String buildId) {
        this.buildId = buildId;
    }

    /**
     * An opaque id of this mode's frontend build, sent as {@link #BUILD_HEADER}: a page of a build with another id
     * reloads, and nginx then serves the fitting one. Random values that say nothing: the normal build holds only its
     * own id, so it learns nothing of a second mode. The same ids are in frontend/src/app/sso/build-id(.full).ts
     * (BuildHeaderTest keeps them equal).
     */
    public String buildId() {
        return buildId;
    }

    /** The authority a login in this mode gets. */
    public String role() {
        return this == FULL ? FULL_ROLE : NORMAL_ROLE;
    }
}
