package ch.personalbudget.tax;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.tax.EstvClient.EstvException;
import ch.personalbudget.tax.EstvClient.Location;
import ch.personalbudget.tax.EstvClient.TooManyRequests;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Searching a place at the ESTV and adding it. The ESTV is replaced by a mock; a fixed clock plays "now". */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("dev")
@Import(MunicipalitySearchApiTest.Config.class)
class MunicipalitySearchApiTest {

    static class MutableClock extends Clock {
        private volatile Instant now = Instant.parse("2026-12-04T10:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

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
    }

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        MutableClock searchTestClock() {
            return new MutableClock();
        }

        @Bean
        @Primary
        EstvClient fakeEstv() {
            return Mockito.mock(EstvClient.class);
        }
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    MockMvc mvc;
    @Autowired
    MutableClock clock;
    @Autowired
    EstvClient estv;
    @Autowired
    PeopleRepo people;
    @Value("${app.demo.username}")
    String demoUser;
    @Value("${app.demo.password}")
    String demoPassword;

    @BeforeEach
    void freshSecond() {
        Mockito.reset(estv);
        clock.advance(Duration.ofMinutes(1)); // never "too fast" because of the previous test
    }

    private MockHttpSession login() throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(demoUser, demoPassword))).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    @Test
    void searchReturnsThePlacesOfTheEstvForTheGivenYear() throws Exception {
        when(estv.searchLocation(anyString(), anyInt())).thenReturn(List.of(new Location("888700000", "Mels", "SG", "8887")));
        mvc.perform(get("/api/municipalities/search").param("q", "8887 Mels").param("year", "2026").session(login()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].locationId").value("888700000"))
                .andExpect(jsonPath("$[0].city").value("Mels"))
                .andExpect(jsonPath("$[0].canton").value("SG"))
                .andExpect(jsonPath("$[0].zip").value("8887"));
        verify(estv).searchLocation(eq("8887 Mels"), eq(2026));
    }

    @Test
    void withoutAYearTheCurrentYearIsUsed() throws Exception {
        when(estv.searchLocation(anyString(), anyInt())).thenReturn(List.of());
        mvc.perform(get("/api/municipalities/search").param("q", "Mels").session(login())).andExpect(status().isOk());
        verify(estv).searchLocation(eq("Mels"), eq(2026));
    }

    @Test
    void tooShortOrEmptySearchesAreRefusedWithoutAskingTheEstv() throws Exception {
        MockHttpSession s = login();
        mvc.perform(get("/api/municipalities/search").param("q", " a ").session(s)).andExpect(status().isBadRequest());
        verify(estv, Mockito.never()).searchLocation(anyString(), anyInt());
    }

    @Test
    void twoSearchesWithinASecondAreRefused() throws Exception {
        when(estv.searchLocation(anyString(), anyInt())).thenReturn(List.of());
        MockHttpSession s = login();
        mvc.perform(get("/api/municipalities/search").param("q", "Mels").session(s)).andExpect(status().isOk());
        mvc.perform(get("/api/municipalities/search").param("q", "Mels").session(s))
                .andExpect(status().isTooManyRequests());
        clock.advance(Duration.ofSeconds(2));
        mvc.perform(get("/api/municipalities/search").param("q", "Mels").session(s)).andExpect(status().isOk());
    }

    @Test
    void estvProblemsAreReportedWithACode() throws Exception {
        MockHttpSession s = login();
        Mockito.doThrow(new EstvException("down")).when(estv).searchLocation(anyString(), anyInt());
        mvc.perform(get("/api/municipalities/search").param("q", "Mels").session(s))
                .andExpect(status().isBadGateway());
        clock.advance(Duration.ofSeconds(2));
        Mockito.doThrow(new TooManyRequests("429", 10)).when(estv).searchLocation(anyString(), anyInt());
        mvc.perform(get("/api/municipalities/search").param("q", "Mels").session(s))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void theSearchNeedsALogin() throws Exception {
        mvc.perform(get("/api/municipalities/search").param("q", "Mels")).andExpect(status().isUnauthorized());
    }

    // ---- adding the found place ----

    @Test
    void aFoundPlaceIsSavedWithItsEstvIdSoNoLookupIsNeededLater() throws Exception {
        MockHttpSession s = login();
        mvc.perform(post("/api/municipalities").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Sargans\",\"canton\":\"sg\",\"estvId\":\"888600000\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estvId").value("888600000"))
                .andExpect(jsonPath("$.canton").value("SG"));
    }

    @Test
    void aSecondPlaceWithTheSameNameGetsTheCantonInItsName() throws Exception {
        MockHttpSession s = login();
        mvc.perform(post("/api/municipalities").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Mels\",\"canton\":\"XX\",\"estvId\":\"1\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.name").value("Mels (XX)"));
        // the same place again: nothing left to tell them apart
        mvc.perform(post("/api/municipalities").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Mels\",\"canton\":\"XX\",\"estvId\":\"1\"}"))
                .andExpect(status().isConflict());
        // without a canton there is no way to make the name unique
        mvc.perform(post("/api/municipalities").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hasle b. B.\"}")).andExpect(status().isConflict());
        assertThat(people.municipalities(people.findUser(demoUser).orElseThrow().id()))
                .extracting(m -> m.name()).contains("Mels", "Mels (XX)");
    }
}
