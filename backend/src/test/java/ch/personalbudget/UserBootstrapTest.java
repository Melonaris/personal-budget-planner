package ch.personalbudget;

import ch.personalbudget.seed.UserBootstrap;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The first user from the environment. No dev profile: the database starts empty. Test values only. */
@SpringBootTest(properties = {"app.admin.username=owner", "app.admin.password=test-only-pass-123"})
@AutoConfigureMockMvc
@Testcontainers
class UserBootstrapTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    MockMvc mvc;

    @Test
    void theFirstUserCanLogInAndHasAnEmptyBaseScenario() throws Exception {
        var login = mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"owner\",\"password\":\"test-only-pass-123\"}"))
                .andExpect(status().isOk()).andReturn();
        MockHttpSession s = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(get("/api/scenarios").session(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Monatsbudget"))
                .andExpect(jsonPath("$[0].isBase").value(true));
    }

    @Test
    void aWrongPasswordIsRejected() throws Exception {
        mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"owner\",\"password\":\"something-else-123\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void thePasswordIsStoredAsAHashNotAsText(@Autowired org.springframework.jdbc.core.simple.JdbcClient jdbc) {
        String stored = jdbc.sql("select password_hash from app_user where username='owner'").query(String.class).single();
        assertThat(stored).startsWith("{bcrypt}").doesNotContain("test-only-pass-123");
    }

    /** Plain unit tests of the checks that run before anything touches the database. */
    @Nested
    class Checks {
        @Test
        void aShortPasswordStopsTheStart() {
            var b = new UserBootstrap(null, null, null, "owner", "short");
            assertThatThrownBy(() -> b.run(null)).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("12");
        }

        @Test
        void aPasswordWithoutUsernameStopsTheStart() {
            var b = new UserBootstrap(null, null, null, "", "long-enough-password");
            assertThatThrownBy(() -> b.run(null)).isInstanceOf(IllegalStateException.class);
        }

        @Test
        void nothingConfiguredMeansNothingHappens() {
            new UserBootstrap(null, null, null, "", "").run(null); // would fail on the null repos if it did anything
        }
    }
}
