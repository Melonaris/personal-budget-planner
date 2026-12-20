package ch.personalbudget.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Puts {@link Mode#BUILD_HEADER} on every answer to a logged-in request (SSO token or dev login): the id of the frontend
 * build that fits the session. A page of the other build reloads (frontend: sso/build-check.ts), for example after
 * leaving full mode in another tab or the SSO service's fallback to normal. nginx never sends the mode itself to the
 * browser. Runs after the login filters, before anything writes the answer.
 */
class BuildHeaderFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getAuthorities().stream()
                .anyMatch(a -> Mode.NORMAL_ROLE.equals(a.getAuthority()) || Mode.FULL_ROLE.equals(a.getAuthority()))) {
            response.setHeader(Mode.BUILD_HEADER, Mode.of(auth).buildId());
        }
        chain.doFilter(request, response);
    }
}
