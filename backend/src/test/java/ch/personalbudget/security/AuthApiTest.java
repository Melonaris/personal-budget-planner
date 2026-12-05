package ch.personalbudget.security;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Login, sessions, rate limit and CSRF without demo mode. The clock is set by the test. Test values only. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@Import(AuthApiTest.TestClock.class)
class AuthApiTest {

    static final String PASSWORD = "test-only-pass-123";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        String hash = new BCryptPasswordEncoder(4).encode(PASSWORD);
        registry.add("app.auth.password-hash", () -> hash);
    }

    static final class MutableClock extends Clock {
        volatile Instant now = Instant.parse("2026-03-10T08:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

        void advance(Duration by) {
            now = now.plus(by);
        }
    }

    @TestConfiguration
    static class TestClock {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock();
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    MutableClock clock;
    @Autowired
    LoginRateLimiter limiter;
    @Autowired
    AuthService auth;
    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void clean() {
        limiter.reset();
        jdbc.sql("delete from auth_session").update();
    }

    private static MockHttpServletRequestBuilder loginRequest(String body, String address) {
        return post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body)
                .with(r -> {
                    r.setRemoteAddr(address);
                    return r;
                });
    }

    private ResultActions tryPassword(String password, String address) throws Exception {
        return mvc.perform(loginRequest("{\"password\":\"%s\"}".formatted(password), address).with(csrf()));
    }

    private Cookie login() throws Exception {
        return tryPassword(PASSWORD, "10.0.0.1").andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SessionCookie.NAME);
    }

    private long sessionRows() {
        return jdbc.sql("select count(*) from auth_session").query(Long.class).single();
    }

    // ---- password ----

    @Test
    void theRightPasswordOpensASessionOfTheOnlyUser() throws Exception {
        var response = tryPassword(PASSWORD, "10.0.0.1").andExpect(status().isNoContent())
                .andExpect(content().string("")).andReturn().getResponse();

        assertThat(response.getHeader("Set-Cookie")).startsWith("budget_session=")
                .contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/").doesNotContain("Max-Age", "Expires");
        Cookie cookie = response.getCookie(SessionCookie.NAME);
        mvc.perform(get("/api/auth/session").cookie(cookie)).andExpect(status().isNoContent());
        mvc.perform(get("/api/scenarios").cookie(cookie)).andExpect(status().isOk());

        // only the hash of the token is stored
        assertThat(jdbc.sql("select token_hash from auth_session").query(String.class).single())
                .isEqualTo(SessionTokens.hash(cookie.getValue())).isNotEqualTo(cookie.getValue()).hasSize(64);
    }

    @Test
    void aWrongOrMissingPasswordIsRejectedWithoutASession() throws Exception {
        tryPassword("something-else-123", "10.0.0.2").andExpect(status().isUnauthorized()).andExpect(content().string(""));
        tryPassword("x".repeat(200), "10.0.0.2").andExpect(status().isUnauthorized());
        mvc.perform(loginRequest("{}", "10.0.0.2").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").with(csrf())).andExpect(status().isUnauthorized());
        assertThat(sessionRows()).isZero();
    }

    @Test
    void withoutASessionOrWithAMadeUpOneTheApiIsClosed() throws Exception {
        mvc.perform(get("/api/scenarios")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/session")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/scenarios").cookie(new Cookie(SessionCookie.NAME, SessionTokens.newToken())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aNewLoginReplacesTheBrowsersOldSession() throws Exception {
        Cookie old = login();
        Cookie fresh = mvc.perform(loginRequest("{\"password\":\"%s\"}".formatted(PASSWORD), "10.0.0.1")
                        .cookie(old).with(csrf()))
                .andExpect(status().isNoContent()).andReturn().getResponse().getCookie(SessionCookie.NAME);
        mvc.perform(get("/api/auth/session").cookie(old)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/session").cookie(fresh)).andExpect(status().isNoContent());
        assertThat(sessionRows()).isOne();
    }

    // ---- rate limit ----

    @Test
    void fiveFailuresBlockTheAddressForAMinute() throws Exception {
        for (int i = 0; i < 5; i++) {
            tryPassword("wrong-password-1", "203.0.113.1").andExpect(status().isUnauthorized());
        }
        tryPassword("wrong-password-1", "203.0.113.1").andExpect(status().isTooManyRequests());
        tryPassword(PASSWORD, "203.0.113.1").andExpect(status().isTooManyRequests()); // not even checked
        tryPassword(PASSWORD, "203.0.113.2").andExpect(status().isNoContent());       // others are not affected

        clock.advance(Duration.ofSeconds(59));
        tryPassword(PASSWORD, "203.0.113.1").andExpect(status().isTooManyRequests());
        clock.advance(Duration.ofSeconds(1));
        tryPassword(PASSWORD, "203.0.113.1").andExpect(status().isNoContent());
    }

    @Test
    void aSuccessfulLoginClearsTheFailures() throws Exception {
        for (int round = 0; round < 3; round++) {
            for (int i = 0; i < 4; i++) {
                tryPassword("wrong-password-1", "203.0.113.3").andExpect(status().isUnauthorized());
            }
            tryPassword(PASSWORD, "203.0.113.3").andExpect(status().isNoContent());
        }
    }

    @Test
    void parallelAttemptsCannotGetPastTheLimit() throws Exception {
        try (var pool = Executors.newFixedThreadPool(20)) {
            List<Callable<Boolean>> attempts = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                attempts.add(() -> limiter.tryAcquire("203.0.113.4"));
            }
            long allowed = 0;
            for (var result : pool.invokeAll(attempts)) {
                allowed += result.get() ? 1 : 0;
            }
            assertThat(allowed).isEqualTo(5);
        }
    }

    // ---- expiry and logout ----

    @Test
    void aSessionEndsEightHoursAfterTheLoginEvenIfUsed() throws Exception {
        Cookie cookie = login();
        clock.advance(Duration.ofHours(4));
        mvc.perform(get("/api/auth/session").cookie(cookie)).andExpect(status().isNoContent());
        clock.advance(Duration.ofHours(4).minusSeconds(1));
        mvc.perform(get("/api/auth/session").cookie(cookie)).andExpect(status().isNoContent());
        clock.advance(Duration.ofSeconds(1));
        mvc.perform(get("/api/auth/session").cookie(cookie)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/scenarios").cookie(cookie)).andExpect(status().isUnauthorized());
    }

    @Test
    void theCleanupDeletesOnlyExpiredSessions() throws Exception {
        login();
        clock.advance(Duration.ofHours(5));
        Cookie younger = login();
        clock.advance(Duration.ofHours(3));

        assertThat(auth.deleteExpired()).isOne();
        assertThat(sessionRows()).isOne();
        mvc.perform(get("/api/auth/session").cookie(younger)).andExpect(status().isNoContent());
    }

    @Test
    void logoutDeletesTheRowAndTheCookie() throws Exception {
        Cookie cookie = login();
        var response = mvc.perform(post("/api/auth/logout").cookie(cookie).with(csrf()))
                .andExpect(status().isNoContent()).andReturn().getResponse();
        assertThat(response.getHeader("Set-Cookie")).startsWith("budget_session=;").contains("Max-Age=0");
        assertThat(sessionRows()).isZero();
        mvc.perform(get("/api/auth/session").cookie(cookie)).andExpect(status().isUnauthorized());
        // logging out without a session is fine
        mvc.perform(post("/api/auth/logout").with(csrf())).andExpect(status().isNoContent());
    }

    // ---- CSRF ----

    @Test
    void changingCallsNeedTheCsrfTokenLoginAndLogoutIncluded() throws Exception {
        mvc.perform(loginRequest("{\"password\":\"%s\"}".formatted(PASSWORD), "10.0.0.1"))
                .andExpect(status().isForbidden());
        mvc.perform(loginRequest("{\"password\":\"%s\"}".formatted(PASSWORD), "10.0.0.1").with(csrf().useInvalidToken()))
                .andExpect(status().isForbidden());
        assertThat(sessionRows()).isZero();

        Cookie cookie = login();
        mvc.perform(post("/api/auth/logout").cookie(cookie)).andExpect(status().isForbidden());
        mvc.perform(post("/api/accounts").cookie(cookie).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"x\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/accounts").cookie(cookie).with(csrf().useInvalidToken())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/session").cookie(cookie)).andExpect(status().isNoContent());
    }
}
