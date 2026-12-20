package ch.personalbudget.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Date;
import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The release setup: SSO on (no profile "dev", so the dev login is off even though src/dev is on the test classpath).
 * Real ES256 tokens, checked with the key set of {@link TestSsoService}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class SsoTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @DynamicPropertySource
    static void sso(DynamicPropertyRegistry registry) {
        TestSsoService.properties().forEach((k, v) -> registry.add(k, () -> v));
    }

    @Autowired
    MockMvc mvc;

    private static MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    @Test
    void withoutATokenEverythingIs401() throws Exception {
        mvc.perform(get("/api/scenarios")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/session")).andExpect(status().isUnauthorized());
    }

    @Test
    void bothModesGetIn() throws Exception {
        for (String mode : List.of("normal", "full")) {
            String token = TestSsoService.token(mode);
            mvc.perform(bearer(get("/api/scenarios"), token)).andExpect(status().isOk());
            // the answer names only the opaque id of the fitting frontend build, never the mode
            mvc.perform(bearer(get("/api/auth/session"), token))
                    .andExpect(status().isNoContent()).andExpect(content().string(""))
                    .andExpect(header().string("X-Build", Mode.valueOf(mode.toUpperCase()).buildId()))
                    .andExpect(header().doesNotExist("X-Sso-Mode"));
        }
    }

    @Test
    void aTokenThatIsWrongInAnyWayIs401() throws Exception {
        List<String> wrong = List.of(
                TestSsoService.token(c -> c.audience("aic.test")),
                TestSsoService.token(c -> c.issuer("https://sso.evil")),
                TestSsoService.token(c -> c.expirationTime(new Date(System.currentTimeMillis() - 60_000))),
                TestSsoService.token(c -> c.expirationTime(null)),
                TestSsoService.token(c -> c.claim("mode", "admin")),
                TestSsoService.token(c -> c.claim("mode", List.of("full"))),
                TestSsoService.token(c -> c.claim("mode", null)),
                TestSsoService.tokenOfAnotherKey("full"),
                "not-a-token");
        for (String token : wrong) {
            mvc.perform(bearer(get("/api/scenarios"), token)).andExpect(status().isUnauthorized())
                    .andExpect(header().doesNotExist("X-Build"));
        }
    }

    @Test
    void aChangeNeedsTheCsrfTokenEvenWithAValidToken() throws Exception {
        String token = TestSsoService.token("full");
        mvc.perform(bearer(post("/api/accounts"), token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"x\"}")).andExpect(status().isForbidden());
        mvc.perform(bearer(post("/api/accounts"), token).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"x\"}")).andExpect(status().isCreated());
    }

    @Test
    void theOldLoginAndTheDevLoginDoNotExist() throws Exception {
        String token = TestSsoService.token("full");
        for (String path : List.of("/api/auth/login", "/api/auth/logout", "/api/auth/demo-login", "/api/dev/login",
                "/api/dev/leave-full")) {
            mvc.perform(bearer(post(path), token).with(csrf())).andExpect(status().isNotFound());
        }
        mvc.perform(bearer(get("/api/auth/mode"), token)).andExpect(status().isNotFound());
        // without a token, the paths are not even open
        mvc.perform(post("/api/dev/login").with(csrf())).andExpect(status().isUnauthorized());
    }
}
