package ch.personalbudget;

import ch.personalbudget.security.DemoPasswordGuard;
import ch.personalbudget.security.SessionCookie;
import jakarta.servlet.http.Cookie;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Logs in through the API and returns the session cookie, for tests that need a logged-in request. */
public final class TestLogin {

    private TestLogin() {
    }

    /** The demo user with data (profile "dev"). */
    public static Cookie demo(MockMvc mvc) throws Exception {
        return login(mvc, DemoPasswordGuard.PASSWORD);
    }

    public static Cookie login(MockMvc mvc, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"%s\"}".formatted(password)))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SessionCookie.NAME);
    }
}
