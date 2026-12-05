package ch.personalbudget;

import ch.personalbudget.security.SessionCookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The whole application, started and stopped like in production, over real HTTP: the start (what it refuses and which
 * user it uses), a session across a restart, and what the server does with forwarded headers. Test values only.
 */
@Testcontainers
class RunningAppTest {

    private static final String PASSWORD = "test-only-pass-123";
    private static final String HASH = new BCryptPasswordEncoder(4).encode(PASSWORD);

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    private JdbcClient jdbc;

    @BeforeEach
    void emptyDatabase() {
        jdbc = JdbcClient.create(new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
                postgres.getPassword()));
        jdbc.sql("drop schema public cascade").update();
        jdbc.sql("create schema public").update();
    }

    private ConfigurableApplicationContext start(String... extra) {
        var args = new java.util.ArrayList<>(List.of(
                "--spring.datasource.url=" + postgres.getJdbcUrl(),
                "--spring.datasource.username=" + postgres.getUsername(),
                "--spring.datasource.password=" + postgres.getPassword(),
                "--server.port=0"));
        args.addAll(List.of(extra));
        return new SpringApplicationBuilder(PersonalBudgetApplication.class).run(args.toArray(String[]::new));
    }

    private ConfigurableApplicationContext startWithPassword() {
        return start("--app.auth.password-hash=" + HASH);
    }

    private long users() {
        return jdbc.sql("select count(*) from app_user").query(Long.class).single();
    }

    private boolean migrated() {
        return jdbc.sql("select to_regclass('public.flyway_schema_history') is not null").query(Boolean.class).single();
    }

    // ---- the start ----

    @Test
    void itRefusesToStartWithoutAHashBeforeTouchingTheDatabase() {
        assertThatThrownBy(() -> start("--app.auth.password-hash=")).hasStackTraceContaining("APP_PASSWORD_HASH is missing");
        assertThat(migrated()).isFalse();
    }

    @Test
    void itRefusesAPlaintextPasswordAndNeverRepeatsIt() {
        assertThatThrownBy(() -> start("--app.auth.password-hash=my-plaintext-secret"))
                .hasStackTraceContaining("APP_PASSWORD_HASH is not a valid bcrypt hash")
                .satisfies(e -> {
                    var trace = new java.io.StringWriter();
                    e.printStackTrace(new java.io.PrintWriter(trace));
                    assertThat(trace.toString()).doesNotContain("my-plaintext-secret");
                });
        assertThat(migrated()).isFalse();
    }

    @Test
    void demoModeRefusesAnyOtherPasswordHash() {
        assertThatThrownBy(() -> start("--spring.profiles.active=dev", "--app.auth.password-hash=" + HASH))
                .hasStackTraceContaining("Demo mode refuses to start");
        assertThat(migrated()).isFalse();
    }

    @Test
    void anEmptyDatabaseGetsTheOneUserOnceWithABaseScenarioAndNoStoredPassword() {
        startWithPassword().close();
        startWithPassword().close();
        assertThat(users()).isOne();
        assertThat(jdbc.sql("select password_hash from app_user").query(String.class).optional()).isEmpty();
        assertThat(jdbc.sql("select name from scenario where is_base").query(String.class).single()).isEqualTo("Monatsbudget");
    }

    @Test
    void moreThanOneUserStopsTheStartAndKeepsEverything() {
        startWithPassword().close();
        jdbc.sql("insert into app_user (username) values ('second')").update();
        assertThatThrownBy(this::startWithPassword).hasStackTraceContaining("The database has 2 users");
        assertThat(users()).isEqualTo(2);
    }

    // ---- over HTTP ----

    /** A browser in small: keeps cookies and sends the CSRF header like Angular does. */
    private static final class Browser {
        private final HttpClient http = HttpClient.newHttpClient();
        private final java.util.Map<String, String> cookies = new java.util.LinkedHashMap<>();
        private final String base;

        Browser(ConfigurableApplicationContext app) {
            base = "http://127.0.0.1:" + app.getEnvironment().getProperty("local.server.port");
        }

        HttpResponse<String> send(String method, String path, String body, String... headers) throws Exception {
            var request = HttpRequest.newBuilder(URI.create(base + path))
                    .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(body))
                    .header("Content-Type", "application/json");
            if (!cookies.isEmpty()) {
                request.header("Cookie", cookies.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
                        .collect(java.util.stream.Collectors.joining("; ")));
            }
            if (cookies.containsKey("XSRF-TOKEN")) {
                request.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
            }
            if (headers.length > 0) {
                request.headers(headers);
            }
            var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            for (String header : response.headers().allValues("set-cookie")) {
                String[] pair = header.split(";", 2)[0].split("=", 2);
                if (pair[1].isEmpty()) {
                    cookies.remove(pair[0]);
                } else {
                    cookies.put(pair[0], pair[1]);
                }
            }
            return response;
        }

        int login(String password, String... headers) throws Exception {
            if (!cookies.containsKey("XSRF-TOKEN")) {
                send("GET", "/api/auth/session", null);
            }
            return send("POST", "/api/auth/login", "{\"password\":\"%s\"}".formatted(password), headers).statusCode();
        }
    }

    @Test
    void aSessionSurvivesARestartAndLogoutEndsIt() throws Exception {
        Browser browser;
        try (var app = startWithPassword()) {
            browser = new Browser(app);
            assertThat(browser.login(PASSWORD)).isEqualTo(204);
        }
        String session = browser.cookies.get(SessionCookie.NAME);

        try (var app = startWithPassword()) {
            var restarted = new Browser(app);
            restarted.cookies.putAll(browser.cookies);
            assertThat(restarted.send("GET", "/api/auth/session", null).statusCode()).isEqualTo(204);
            assertThat(restarted.send("GET", "/api/scenarios", null).body()).contains("Monatsbudget");

            // CSRF over real HTTP: the cookie's token works again and again, without it a change is refused
            assertThat(restarted.send("POST", "/api/accounts", "{\"name\":\"Eins\"}").statusCode()).isEqualTo(201);
            assertThat(restarted.send("POST", "/api/accounts", "{\"name\":\"Zwei\"}").statusCode()).isEqualTo(201);
            String token = restarted.cookies.remove("XSRF-TOKEN");
            assertThat(restarted.send("POST", "/api/accounts", "{\"name\":\"Drei\"}").statusCode()).isEqualTo(403);

            restarted.cookies.put("XSRF-TOKEN", token);
            assertThat(restarted.send("POST", "/api/auth/logout", null).statusCode()).isEqualTo(204);
            restarted.cookies.put(SessionCookie.NAME, session);
            assertThat(restarted.send("GET", "/api/auth/session", null).statusCode()).isEqualTo(401);
        }
    }

    @Test
    void theRateLimitUsesTheAddressTheFrontendForwards() throws Exception {
        try (var app = startWithPassword()) {
            var browser = new Browser(app); // 127.0.0.1, a private address like the frontend container
            for (int i = 0; i < 5; i++) {
                assertThat(browser.login("wrong-password-1", "X-Forwarded-For", "203.0.113.7")).isEqualTo(401);
            }
            assertThat(browser.login(PASSWORD, "X-Forwarded-For", "203.0.113.7")).isEqualTo(429);
            // anything put in front of the last public address is not believed
            assertThat(browser.login(PASSWORD, "X-Forwarded-For", "198.51.100.1, 203.0.113.7")).isEqualTo(429);
            // X-Real-IP and Forwarded do not change who the client is
            assertThat(browser.login(PASSWORD, "X-Forwarded-For", "203.0.113.7", "X-Real-IP", "198.51.100.2",
                    "Forwarded", "for=198.51.100.3")).isEqualTo(429);
            assertThat(browser.login(PASSWORD, "X-Forwarded-For", "203.0.113.8")).isEqualTo(204);
        }
    }
}
