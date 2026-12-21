package ch.personalbudget;

import ch.personalbudget.dev.DevLogin;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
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
 * The whole application, started and stopped like in production, over real HTTP: the start (what it refuses and what it
 * creates) and CSRF with a logged-in browser. Test values only.
 */
@Testcontainers
class RunningAppTest {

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

    private boolean tableExists(String name) {
        return jdbc.sql("select to_regclass('public.' || :n) is not null").param("n", name).query(Boolean.class).single();
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    /** The database as an older version left it, up to the given migration. */
    private void migrateTo(String version) {
        Flyway.configure().dataSource(new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
                postgres.getPassword())).target(version).load().migrate();
    }

    private boolean migrated() {
        return jdbc.sql("select to_regclass('public.flyway_schema_history') is not null").query(Boolean.class).single();
    }

    // ---- the start ----

    @Test
    void anEmptyDatabaseGetsABaseScenarioAndTheFirstUseOnce() {
        start().close();
        String since = jdbc.sql("select value from app_settings where key='tasks_since'").query(String.class).single();
        start().close();
        assertThat(jdbc.sql("select key from app_settings").query(String.class).list()).containsExactly("tasks_since");
        assertThat(jdbc.sql("select value from app_settings").query(String.class).single()).isEqualTo(since);
        assertThat(count("select count(*) from scenario")).isOne();
        assertThat(count("select count(*) from budget_group where kind='SAVINGS'")).isOne();
        assertThat(tableExists("app_user")).isFalse();
        assertThat(tableExists("auth_session")).isFalse(); // V36: the old login's sessions
    }

    @Test
    void moreThanOneUserStopsTheStartAndChangesNothing() {
        migrateTo("26"); // as 1.3.0 left it: even the migration that is fine on its own is not applied
        jdbc.sql("insert into app_user (username, password_hash) values ('a','x'),('b','x')").update();
        assertThatThrownBy(() -> start()).hasStackTraceContaining("The database has 2 users")
                .hasStackTraceContaining("Nothing was changed");
        assertThat(count("select count(*) from app_user")).isEqualTo(2);
        assertThat(tableExists("auth_session")).isFalse();
        assertThat(tableExists("app_settings")).isFalse();
        assertThat(jdbc.sql("select max(version::int) from flyway_schema_history").query(Integer.class).single())
                .isEqualTo(26);
    }

    @Test
    void demoModeRefusesADatabaseWithRealDataAndKeepsIt() {
        start().close();
        assertThatThrownBy(() -> start("--spring.profiles.active=dev"))
                .hasStackTraceContaining("holds data that is not demo data");
        assertThat(count("select count(*) from scenario")).isOne();
        assertThat(jdbc.sql("select key from app_settings").query(String.class).list()).containsExactly("tasks_since");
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

        /** The dev login (src/dev is on the test classpath); in production the SSO service's token does this. */
        int login(String password) throws Exception {
            if (!cookies.containsKey("XSRF-TOKEN")) {
                send("GET", "/api/auth/session", null);
            }
            return send("POST", "/api/dev/login", "{\"password\":\"%s\"}".formatted(password)).statusCode();
        }
    }

    @Test
    void theThemeStylesheetNeedsNoLoginAndExistsOnlyWithAHue() throws Exception {
        try (var app = start("--app.theme.hue=155")) {
            var css = new Browser(app).send("GET", "/_sso/theme.css", null);
            assertThat(css.statusCode()).isEqualTo(200);
            assertThat(css.body()).isEqualTo(":root { --hue: 155; }\n");
            assertThat(css.headers().firstValue("Content-Type")).hasValueSatisfying(t -> assertThat(t).startsWith("text/css"));
            assertThat(css.headers().allValues("Cache-Control")).containsExactly("no-store");
        }
        // unset and empty (compose passes an empty variable through) are the same
        for (String[] args : new String[][] {{}, {"--app.theme.hue="}}) {
            try (var app = start(args)) {
                assertThat(new Browser(app).send("GET", "/_sso/theme.css", null).statusCode()).isEqualTo(404);
            }
        }
    }

    @Test
    void anInvalidHueStopsTheStart() {
        for (String hue : List.of("green", "NaN", "-1", "360.5")) {
            assertThatThrownBy(() -> start("--app.theme.hue=" + hue)).hasStackTraceContaining("app.theme");
        }
    }

    @Test
    void csrfAndLogoutOverRealHttp() throws Exception {
        try (var app = start("--app.sso.enabled=false")) {
            var browser = new Browser(app);
            assertThat(browser.send("GET", "/api/scenarios", null).statusCode()).isEqualTo(401);
            assertThat(browser.login("wrong")).isEqualTo(401);
            assertThat(browser.login("demo-normal")).isEqualTo(204);
            String session = browser.cookies.get(DevLogin.COOKIE);
            assertThat(browser.send("GET", "/api/auth/session", null).statusCode()).isEqualTo(204);
            assertThat(browser.send("GET", "/api/scenarios", null).body()).contains("Monatsbudget");

            // CSRF over real HTTP: the cookie's token works again and again, without it a change is refused
            assertThat(browser.send("POST", "/api/accounts", "{\"name\":\"Eins\"}").statusCode()).isEqualTo(201);
            assertThat(browser.send("POST", "/api/accounts", "{\"name\":\"Zwei\"}").statusCode()).isEqualTo(201);
            String token = browser.cookies.remove("XSRF-TOKEN");
            assertThat(browser.send("POST", "/api/accounts", "{\"name\":\"Drei\"}").statusCode()).isEqualTo(403);

            browser.cookies.put("XSRF-TOKEN", token);
            assertThat(browser.send("POST", "/api/dev/logout", null).statusCode()).isEqualTo(204);
            browser.cookies.put(DevLogin.COOKIE, session);
            assertThat(browser.send("GET", "/api/auth/session", null).statusCode()).isEqualTo(401);
        }
    }
}
