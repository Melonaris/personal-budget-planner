package ch.personalbudget;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Without demo mode (default profile) the one-click demo login must not exist. */
// any valid bcrypt hash: the app does not start without one
@SpringBootTest(properties = "app.auth.password-hash=$2a$10$sroUtDhZoS6yR8Anc7kOKeKHHa/GQIC.HyXHPAm62EUO3cFcHOUga")
@AutoConfigureMockMvc
@Testcontainers
class DemoLoginOffTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    MockMvc mvc;

    @Test
    void demoLoginIsNotAvailable() throws Exception {
        mvc.perform(get("/api/auth/mode")).andExpect(status().isOk()).andExpect(jsonPath("$.demo").value(false));
        mvc.perform(post("/api/auth/demo-login").with(csrf())).andExpect(status().isNotFound());
    }
}
