package ch.personalbudget.web;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.security.AuthService;
import ch.personalbudget.security.SessionCookie;
import ch.personalbudget.seed.DemoSeeder;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Login, logout and a session check. A successful login answers 204 with a cookie holding an opaque token, a wrong
 * password a bare 401, too many failed attempts a bare 429.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    /** Never logged. */
    public record LoginRequest(String password) {
        @Override
        public String toString() {
            return "LoginRequest[redacted]";
        }
    }

    /** Which demo user to log in as: the one with demo data (default) or the empty one. */
    public record DemoRequest(boolean empty) {
    }

    /** Tells the login page whether the demo buttons are shown. */
    public record Mode(boolean demo) {
    }

    private final AuthService auth;
    private final PeopleRepo people;
    private final boolean demoMode;
    private final ObjectProvider<DemoSeeder> demoSeeder;

    public AuthController(AuthService auth, PeopleRepo people, @Value("${app.seed-demo:false}") boolean demoMode,
                          ObjectProvider<DemoSeeder> demoSeeder) {
        this.auth = auth;
        this.people = people;
        this.demoMode = demoMode;
        this.demoSeeder = demoSeeder;
    }

    @GetMapping("/mode")
    public Mode mode() {
        return new Mode(demoMode);
    }

    /**
     * Demo mode only (profile "dev", invented data): logs in as one of the two demo users without a password.
     * Outside demo mode this endpoint does not exist (404), so it can never open a real account.
     */
    @PostMapping("/demo-login")
    public ResponseEntity<Void> demoLogin(@RequestBody(required = false) DemoRequest body, HttpServletRequest request) {
        if (!demoMode) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        boolean empty = body != null && body.empty();
        if (empty) {
            demoSeeder.ifAvailable(DemoSeeder::resetEmptyUser); // the empty demo always starts empty
        }
        long user = people.userId(empty ? DemoSeeder.EMPTY_USERNAME : DemoSeeder.USERNAME).orElseThrow();
        return loggedIn(auth.startSession(user, SessionCookie.read(request).orElse(null)));
    }

    @PostMapping("/login")
    public ResponseEntity<Void> login(@RequestBody(required = false) LoginRequest body, HttpServletRequest request) {
        // the remote address is the real client's: see server.forward-headers-strategy and frontend/nginx.conf
        AuthService.LoginResult result = auth.attemptLogin(body == null ? null : body.password(),
                request.getRemoteAddr(), SessionCookie.read(request).orElse(null));
        return switch (result.outcome()) {
            case RATE_LIMITED -> ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).build();
            case WRONG_PASSWORD -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
            case SUCCESS -> loggedIn(result.token());
        };
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        auth.logout(SessionCookie.read(request).orElse(null));
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, SessionCookie.clear().toString()).build();
    }

    /** 204 while the session is valid, otherwise 401 from the security layer. */
    @GetMapping("/session")
    public ResponseEntity<Void> session() {
        return ResponseEntity.noContent().build();
    }

    private static ResponseEntity<Void> loggedIn(String token) {
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, SessionCookie.create(token).toString())
                .build();
    }
}
