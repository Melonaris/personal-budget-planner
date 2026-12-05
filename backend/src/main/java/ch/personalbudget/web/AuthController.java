package ch.personalbudget.web;

import ch.personalbudget.security.AppUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import ch.personalbudget.seed.DemoSeeder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public record LoginRequest(@NotBlank String username, @NotBlank String password) {
    }

    public record Me(long id, String username) {
    }

    /** Which demo user to log in as: the one with demo data (default) or the empty one. */
    public record DemoRequest(boolean empty) {
    }

    /** Tells the login page whether the demo buttons are shown. */
    public record Mode(boolean demo) {
    }

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;

    private final boolean demoMode;
    private final String demoUsername;
    private final String demoPassword;
    private final String emptyUsername;
    private final String emptyPassword;
    private final ObjectProvider<DemoSeeder> demoSeeder;

    public AuthController(AuthenticationManager authenticationManager,
                          SecurityContextRepository securityContextRepository,
                          @Value("${app.seed-demo:false}") boolean demoMode,
                          @Value("${app.demo.username:}") String demoUsername,
                          @Value("${app.demo.password:}") String demoPassword,
                          @Value("${app.demo.empty-username:}") String emptyUsername,
                          @Value("${app.demo.empty-password:}") String emptyPassword,
                          ObjectProvider<DemoSeeder> demoSeeder) {
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
        this.demoMode = demoMode;
        this.demoUsername = demoUsername;
        this.demoPassword = demoPassword;
        this.emptyUsername = emptyUsername;
        this.emptyPassword = emptyPassword;
        this.demoSeeder = demoSeeder;
    }

    @GetMapping("/mode")
    public Mode mode() {
        return new Mode(demoMode);
    }

    /**
     * Demo mode only (profile "dev", invented data): logs in as one of the two demo users without typing credentials.
     * Outside demo mode this endpoint does not exist (404), so it can never open a real account.
     */
    @PostMapping("/demo-login")
    public Me demoLogin(@RequestBody(required = false) DemoRequest body, HttpServletRequest request,
                        HttpServletResponse response) {
        if (!demoMode) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        boolean empty = body != null && body.empty();
        if (empty) {
            demoSeeder.ifAvailable(DemoSeeder::resetEmptyUser); // the empty demo always starts empty
        }
        return authenticate(empty ? emptyUsername : demoUsername, empty ? emptyPassword : demoPassword, request, response);
    }

    @PostMapping("/login")
    public Me login(@Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        return authenticate(body.username(), body.password(), request, response);
    }

    private Me authenticate(String username, String password, HttpServletRequest request, HttpServletResponse response) {
        Authentication auth;
        try {
            auth = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(username, password));
        } catch (AuthenticationException e) {
            // same answer for "unknown user" and "wrong password"
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Login fehlgeschlagen",
                    new BadCredentialsException("bad credentials"));
        }
        if (request.getSession(false) != null) {
            request.changeSessionId(); // protects against session fixation
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
        AppUser user = (AppUser) auth.getPrincipal();
        return new Me(user.id(), user.getUsername());
    }

    @PostMapping("/logout")
    public void logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }

    @GetMapping("/me")
    public Me me(@AuthenticationPrincipal AppUser user) {
        return new Me(user.id(), user.getUsername());
    }
}
