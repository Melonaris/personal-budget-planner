package ch.personalbudget;

import ch.personalbudget.dev.DevLogin;
import jakarta.servlet.http.Cookie;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Logs in through the dev login (src/dev, on the test classpath; profile "dev" switches the SSO service off) and returns
 * its session cookie, for tests about the API itself. The SSO service's token is tested in security/SsoTest.
 */
public final class TestLogin {

    private TestLogin() {
    }

    /** The demo data, normal mode. */
    public static Cookie demo(MockMvc mvc) throws Exception {
        return login(mvc, "demo-normal");
    }

    public static Cookie login(MockMvc mvc, String password) throws Exception {
        return mvc.perform(post("/api/dev/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"%s\"}".formatted(password)))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(DevLogin.COOKIE);
    }
}
