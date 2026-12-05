package ch.personalbudget.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Reads the session cookie and, if its session exists and has not expired, marks the request as
 * logged in. Otherwise the request stays unauthenticated and protected endpoints answer 401.
 * Created by SecurityConfig, deliberately not a bean, so it is not also registered as a plain servlet filter.
 */
final class SessionAuthFilter extends OncePerRequestFilter {

    private final AuthService auth;

    SessionAuthFilter(AuthService auth) {
        this.auth = auth;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (SessionCookie.read(request).filter(auth::isValid).isPresent()) {
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            // the app has one person: there is no user to carry, only "logged in"
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("session", null, List.of()));
            SecurityContextHolder.setContext(context);
        }
        chain.doFilter(request, response);
    }
}
