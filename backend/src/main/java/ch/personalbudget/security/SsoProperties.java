package ch.personalbudget.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The SSO service, the single sign-on (application.yml, app.sso).
 *
 * @param enabled  true: every request needs the SSO service's token. false: the dev login, which exists only in the dev
 *                 build (-Pdev); the release build refuses to start with false
 * @param issuer   the token's iss, the SSO service's public address
 * @param jwksUri  where the SSO service's public keys are
 * @param audience the token's aud: this app's host
 */
@ConfigurationProperties("app.sso")
public record SsoProperties(boolean enabled, String issuer, String jwksUri, String audience) {
}
