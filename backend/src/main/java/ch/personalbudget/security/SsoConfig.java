package ch.personalbudget.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.authentication.AuthenticationEntryPointFailureHandler;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Logged in means: nginx passed on the SSO service's token ("Authorization: Bearer", ES256), it is valid for this app,
 * and its mode is normal or full. Anything else is 401.
 */
@Configuration
@ConditionalOnProperty(name = "app.sso.enabled", havingValue = "true", matchIfMissing = true)
public class SsoConfig {

    static final String NORMAL_MODE = "normal";
    static final String FULL_MODE = "full";

    /** Tokens live 60 s; a little slack for clocks, not the default minute. */
    private static final Duration CLOCK_SKEW = Duration.ofSeconds(5);

    /** Everything a token must satisfy besides its signature. Also used by the tests. */
    public static OAuth2TokenValidator<Jwt> validator(SsoProperties sso) {
        return new DelegatingOAuth2TokenValidator<>(List.of(
                new JwtClaimValidator<Instant>("exp", Objects::nonNull),
                new JwtTimestampValidator(CLOCK_SKEW),
                new JwtIssuerValidator(sso.issuer()),
                new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains(sso.audience())),
                // Object: a mode that is not a string (an array, a number) is refused, not a crash
                new JwtClaimValidator<Object>("mode", m -> NORMAL_MODE.equals(m) || FULL_MODE.equals(m))));
    }

    @Bean
    JwtDecoder jwtDecoder(SsoProperties sso) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(sso.jwksUri())
                .jwsAlgorithm(SignatureAlgorithm.ES256)
                .build();
        decoder.setJwtValidator(validator(sso));
        return decoder;
    }

    /**
     * The bearer filter is added by hand, not with http.oauth2ResourceServer(): that one switches CSRF off for every
     * request carrying a token, and nginx adds the token to any request with the SSO service's cookie, which other
     * *.schwiede.ch pages can make the browser send.
     */
    @Bean
    LoginMethod ssoLogin(JwtDecoder decoder) {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        // the validator only lets "normal" and "full" through
        converter.setJwtGrantedAuthoritiesConverter(jwt -> List.of(new SimpleGrantedAuthority(
                (FULL_MODE.equals(jwt.getClaimAsString("mode")) ? Mode.FULL : Mode.NORMAL).role())));
        JwtAuthenticationProvider provider = new JwtAuthenticationProvider(decoder);
        provider.setJwtAuthenticationConverter(converter);

        BearerTokenAuthenticationFilter filter = new BearerTokenAuthenticationFilter(new ProviderManager(provider));
        filter.setAuthenticationFailureHandler(
                new AuthenticationEntryPointFailureHandler(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)));
        return http -> http.addFilterBefore(filter, AnonymousAuthenticationFilter.class);
    }
}
