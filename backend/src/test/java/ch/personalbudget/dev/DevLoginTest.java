package ch.personalbudget.dev;

import ch.personalbudget.security.Mode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The dev build's login (profile "dev": SSO off, demo data). Never in a release; see DevLogin. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("dev")
class DevLoginTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    MockMvc mvc;

    private Cookie login(String password) throws Exception {
        return mvc.perform(post("/api/dev/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"%s\"}".formatted(password)))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(DevLogin.COOKIE);
    }

    @Test
    void theTwoPasswordsOpenTheTwoModes() throws Exception {
        mvc.perform(get("/api/auth/session").cookie(login("demo-normal")))
                .andExpect(status().isNoContent()).andExpect(header().string("X-Build", Mode.NORMAL.buildId()))
                .andExpect(header().doesNotExist("X-Sso-Mode"));
        mvc.perform(get("/api/auth/session").cookie(login("demo-full")))
                .andExpect(status().isNoContent()).andExpect(header().string("X-Build", Mode.FULL.buildId()))
                .andExpect(header().doesNotExist("X-Sso-Mode"));
    }

    @Test
    void aWrongPasswordIsRefused() throws Exception {
        mvc.perform(post("/api/dev/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"demo-Password-2026\"}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/scenarios")).andExpect(status().isUnauthorized());
    }

    @Test
    void leaveFullIsANativeFormPostBackToThePage() throws Exception {
        Cookie full = login("demo-full");
        // no XSRF token: a plain form post, like /_sso/leave-full
        mvc.perform(post("/api/dev/leave-full").cookie(full).header("Referer", "http://localhost:8091/lohn?x=1"))
                .andExpect(status().isSeeOther()).andExpect(header().string("Location", "/lohn?x=1"));
        mvc.perform(get("/api/auth/session").cookie(full)).andExpect(header().string("X-Build", Mode.NORMAL.buildId()));
    }

    @Test
    void leaveFullGoesOnlyToAPageOfThisSite() {
        assertThat(DevLoginController.backTo("https://evil.example/x")).isEqualTo("/x");
        assertThat(DevLoginController.backTo(null)).isEqualTo("/");
        assertThat(DevLoginController.backTo("//evil.example/x")).isEqualTo("/x");
        assertThat(DevLoginController.backTo("http://localhost:8091//evil.example")).isEqualTo("/");
        assertThat(DevLoginController.backTo("not a url")).isEqualTo("/");
    }

    @Test
    void theCheckForTheLocalProxyTellsTheMode() throws Exception {
        mvc.perform(get("/api/dev/check")).andExpect(status().isNoContent())
                .andExpect(header().doesNotExist("X-Sso-Mode"));
        mvc.perform(get("/api/dev/check").cookie(login("demo-full"))).andExpect(header().string("X-Sso-Mode", "full"));
    }

    @Test
    void logoutEndsTheSession() throws Exception {
        Cookie s = login("demo-normal");
        mvc.perform(post("/api/dev/logout").cookie(s).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/session").cookie(s)).andExpect(status().isUnauthorized());
    }
}
