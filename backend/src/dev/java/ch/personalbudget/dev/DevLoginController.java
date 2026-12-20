package ch.personalbudget.dev;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.Map;

/** DEV BUILD ONLY: see {@link DevLogin}. */
@RestController
@RequestMapping("/api/dev")
@ConditionalOnProperty(name = "app.sso.enabled", havingValue = "false")
public class DevLoginController {

    /** Never logged. */
    public record LoginRequest(String password) {
        @Override
        public String toString() {
            return "LoginRequest[redacted]";
        }
    }

    private final DevLogin devLogin;

    public DevLoginController(DevLogin devLogin) {
        this.devLogin = devLogin;
    }

    @PostMapping("/login")
    public ResponseEntity<Void> login(@RequestBody(required = false) LoginRequest body) {
        return devLogin.login(body == null ? null : body.password())
                .map(cookie -> ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie.toString()).<Void>build())
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, devLogin.logout(request).toString()).build();
    }

    /** Like the SSO service's leave-full: a native form post, answered with 303 back to the page it came from. */
    @PostMapping("/leave-full")
    public ResponseEntity<Void> leaveFull(HttpServletRequest request) {
        devLogin.leaveFull(request);
        return ResponseEntity.status(HttpStatus.SEE_OTHER)
                .header(HttpHeaders.LOCATION, backTo(request.getHeader(HttpHeaders.REFERER))).build();
    }

    /** Lets the dev frontend tell the dev login from the SSO service (where this path needs a token, so 401). */
    @GetMapping("/login-enabled")
    public Map<String, Boolean> enabled() {
        return Map.of("enabled", true);
    }

    /**
     * For the local compose proxy (dev/proxy.conf), which picks the frontend build by the mode like the gitops nginx:
     * always 204, with X-Sso-Mode only for a dev session. The proxy keeps that header from the browser.
     */
    @GetMapping("/check")
    public ResponseEntity<Void> check(HttpServletRequest request) {
        var answer = ResponseEntity.noContent();
        devLogin.mode(request).ifPresent(m -> answer.header(DevLogin.MODE_HEADER, m.name().toLowerCase()));
        return answer.build();
    }

    /** Only the path of the Referer, so the answer can only lead to a page of this site. */
    static String backTo(String referer) {
        try {
            URI uri = URI.create(referer);
            String path = uri.getRawPath();
            if (path == null || !path.startsWith("/") || path.startsWith("//")) {
                return "/";
            }
            return uri.getRawQuery() == null ? path : path + "?" + uri.getRawQuery();
        } catch (RuntimeException e) {
            return "/";
        }
    }
}
