package ch.personalbudget.security;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import ch.personalbudget.web.ThemeController;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Who is logged in is decided by exactly one {@link LoginMethod}: the SSO service's token in the release build. No HTTP
 * session, no form login, no basic auth. Everything under /api needs a login in either mode, except the health check; the
 * theme stylesheet is open too.
 */
@Configuration
@EnableConfigurationProperties(SsoProperties.class)
public class SecurityConfig {

    static final String NO_LOGIN_METHOD = "app.sso.enabled=false needs the dev build (-Pdev)";

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, List<LoginMethod> loginMethods) throws Exception {
        // the release build has no login besides the SSO service's token: without it, it does not start
        if (loginMethods.size() != 1) {
            throw new IllegalStateException(NO_LOGIN_METHOD);
        }
        LoginMethod login = loginMethods.get(0);
        login.apply(http);
        http
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(r -> r.disable())
                .authorizeHttpRequests(a -> {
                    // error pages of requests that already passed the checks (otherwise a 500 would look like a 401)
                    a.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                            .requestMatchers("/actuator/health").permitAll()
                            // the hue only, also for a page that is not logged in yet
                            .requestMatchers(HttpMethod.GET, ThemeController.PATH).permitAll();
                    if (login.openPaths().length > 0) {
                        a.requestMatchers(login.openPaths()).permitAll();
                    }
                    a.anyRequest().hasAnyAuthority(Mode.NORMAL_ROLE, Mode.FULL_ROLE);
                })
                // The browser app reads the XSRF-TOKEN cookie and sends it back in the X-XSRF-TOKEN header. Stays on
                // behind the SSO service: nginx adds the token to every request carrying the SSO service's cookie
                // (SameSite=Lax, for all of schwiede.ch), while the XSRF cookie is this host's only.
                .csrf(c -> c
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        // every request is authenticated anew; without this each of them would count as a login and
                        // throw the CSRF token away
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy()))
                .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class)
                // after every login filter (they all run before the anonymous one)
                .addFilterAfter(new BuildHeaderFilter(), AnonymousAuthenticationFilter.class)
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .logout(l -> l.disable());
        return http.build();
    }

    /** Makes sure the CSRF cookie is sent on every response (otherwise it would only appear lazily). */
    static final class CsrfCookieFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                        FilterChain chain) throws ServletException, IOException {
            CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
            if (token != null) {
                token.getToken();
            }
            chain.doFilter(request, response);
        }
    }
}
