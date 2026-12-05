package ch.personalbudget.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseCookie;

import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;

/**
 * The session cookie: HttpOnly (JavaScript can't read it), Secure (browsers treat localhost as a secure context, so
 * local development over plain HTTP works), SameSite=Strict, and a browser-session cookie (no Max-Age). The session on
 * the server still ends 8 hours after the login.
 */
public final class SessionCookie {

    public static final String NAME = "budget_session";

    private SessionCookie() {
    }

    public static ResponseCookie create(String token) {
        return base(token).build();
    }

    public static ResponseCookie clear() {
        return base("").maxAge(Duration.ZERO).build();
    }

    private static ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(NAME, value).httpOnly(true).secure(true).sameSite("Strict").path("/");
    }

    public static Optional<String> read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        return Arrays.stream(cookies)
                .filter(c -> NAME.equals(c.getName()))
                .map(Cookie::getValue)
                .filter(v -> v != null && !v.isBlank())
                .findFirst();
    }
}
