package ch.personalbudget.security;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The release build refuses to start with app.sso.enabled=false: then SsoConfig adds no login method, and the release
 * jar has no other (the dev login is only in the dev build; backend/Dockerfile checks the jar). The tests have src/dev
 * on their classpath, so this is checked on SecurityConfig itself.
 */
class StartupTest {

    @Test
    void withoutALoginMethodTheSecurityConfigRefuses() {
        assertThatThrownBy(() -> new SecurityConfig().filterChain(null, List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("app.sso.enabled=false needs the dev build (-Pdev)");
    }

    @Test
    void twoLoginMethodsAreRefusedToo() {
        LoginMethod any = http -> { };
        assertThatThrownBy(() -> new SecurityConfig().filterChain(null, List.of(any, any)))
                .isInstanceOf(IllegalStateException.class);
    }
}
