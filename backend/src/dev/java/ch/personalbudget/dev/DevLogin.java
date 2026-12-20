package ch.personalbudget.dev;

import ch.personalbudget.security.LoginMethod;
import ch.personalbudget.security.Mode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * DEV BUILD ONLY (-Pdev, src/dev): a login without the SSO service, for app.sso.enabled=false on this machine. The
 * passwords demo-normal and demo-full open the two modes; the sessions live in memory. A session gets the same
 * authority as the SSO service's token of its mode, so the rest of the app (X-Build included) sees no difference.
 * /api/dev/check tells the local proxy the mode (X-Sso-Mode), as the SSO service tells the gitops nginx. The release jar must never contain this
 * class (backend/Dockerfile checks it).
 */
@Configuration
@ConditionalOnProperty(name = "app.sso.enabled", havingValue = "false")
public class DevLogin {

    public static final String COOKIE = "budget_dev_session";
    static final String NORMAL_PASSWORD = "demo-normal";
    static final String FULL_PASSWORD = "demo-full";
    /** The header the SSO service's check answers the gitops nginx with; here the answer of /api/dev/check. */
    static final String MODE_HEADER = "X-Sso-Mode";
    /** A native form post like the SSO service's /_sso/leave-full: it carries no XSRF header. */
    static final String LEAVE_FULL = "/api/dev/leave-full";

    private final Map<String, Mode> sessions = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    @Bean
    LoginMethod devLoginMethod() {
        return new LoginMethod() {
            @Override
            public void apply(HttpSecurity http) throws Exception {
                http.addFilterBefore(filter(), AnonymousAuthenticationFilter.class)
                        .csrf(c -> c.ignoringRequestMatchers(LEAVE_FULL));
            }

            @Override
            public String[] openPaths() {
                return new String[]{"/api/dev/login", "/api/dev/logout", LEAVE_FULL, "/api/dev/login-enabled",
                        "/api/dev/check"};
            }
        };
    }

    /** A new session for one of the two passwords, else empty. */
    Optional<ResponseCookie> login(String password) {
        Mode mode = NORMAL_PASSWORD.equals(password) ? Mode.NORMAL : FULL_PASSWORD.equals(password) ? Mode.FULL : null;
        if (mode == null) {
            return Optional.empty();
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.put(id, mode);
        return Optional.of(cookie(id, -1));
    }

    ResponseCookie logout(HttpServletRequest request) {
        read(request).ifPresent(sessions::remove);
        return cookie("", 0);
    }

    /** The session's mode, for /api/dev/check. */
    Optional<Mode> mode(HttpServletRequest request) {
        return read(request).map(sessions::get);
    }

    /** Full → normal; the session stays. Nothing happens without a full session. */
    void leaveFull(HttpServletRequest request) {
        read(request).ifPresent(id -> sessions.computeIfPresent(id, (k, m) -> Mode.NORMAL));
    }

    private static ResponseCookie cookie(String value, long maxAge) {
        // not Secure: the dev login runs on http://localhost
        return ResponseCookie.from(COOKIE, value).httpOnly(true).sameSite("Strict").path("/").maxAge(maxAge).build();
    }

    private static Optional<String> read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        return Arrays.stream(cookies).filter(c -> COOKIE.equals(c.getName())).map(Cookie::getValue).findFirst();
    }

    private OncePerRequestFilter filter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                            FilterChain chain) throws ServletException, IOException {
                Optional<Mode> mode = read(request).map(sessions::get);
                if (mode.isPresent()) {
                    SecurityContext context = SecurityContextHolder.createEmptyContext();
                    context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("dev", null,
                            List.of(new SimpleGrantedAuthority(mode.get().role()))));
                    SecurityContextHolder.setContext(context);
                }
                chain.doFilter(request, response);
            }
        };
    }
}
