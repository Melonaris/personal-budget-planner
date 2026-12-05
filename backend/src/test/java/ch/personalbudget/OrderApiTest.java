package ch.personalbudget;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Reordering groups, positions and savings positions. Each test works on its own copy of the demo budget. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("dev")
class OrderApiTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    MockMvc mvc;
    @Value("${app.demo.username}")
    String demoUser;
    @Value("${app.demo.password}")
    String demoPassword;

    private MockHttpSession demo() throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(demoUser, demoPassword)))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }

    private String send(MockHttpSession s, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder r,
                        String body, int expected) throws Exception {
        return mvc.perform(r.session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
    }

    private long copy(MockHttpSession s, String name) throws Exception {
        String body = send(s, post("/api/scenarios"), "{\"name\":\"%s\"}".formatted(name), 201);
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private String detail(MockHttpSession s, long id) throws Exception {
        return mvc.perform(get("/api/scenarios/" + id).session(s)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static List<Long> ids(String json, String path) {
        List<Number> found = JsonPath.read(json, path);
        return found.stream().map(Number::longValue).toList();
    }

    private static <T> List<T> reversed(List<T> list) {
        return new ArrayList<>(list).reversed();
    }

    private static final String NORMAL_GROUPS = "$.groups[?(@.group.kind=='NORMAL')].group.id";

    @Test
    void groupsKeepTheirNewOrderAndSparenStaysLast() throws Exception {
        MockHttpSession s = demo();
        long scenario = copy(s, "Order groups");
        List<Long> before = ids(detail(s, scenario), NORMAL_GROUPS);

        send(s, put("/api/scenarios/%d/groups/order".formatted(scenario)), reversed(before).toString(), 204);

        String after = detail(s, scenario);
        assertThat(ids(after, NORMAL_GROUPS)).isEqualTo(reversed(before));
        List<String> kinds = JsonPath.read(after, "$.groups[*].group.kind");
        assertThat(kinds.getLast()).isEqualTo("SAVINGS");

        // a new group lands below the others, also after one was deleted
        mvc.perform(delete("/api/groups/" + reversed(before).getFirst()).session(s).with(csrf()))
                .andExpect(status().isNoContent());
        String added = send(s, post("/api/scenarios/%d/groups".formatted(scenario)), "{\"name\":\"Neu\"}", 201);
        assertThat(ids(detail(s, scenario), NORMAL_GROUPS).getLast())
                .isEqualTo(((Number) JsonPath.read(added, "$.id")).longValue());
    }

    @Test
    void positionsKeepTheirNewOrder() throws Exception {
        MockHttpSession s = demo();
        long scenario = copy(s, "Order items");
        long group = ids(detail(s, scenario), NORMAL_GROUPS).getFirst();
        String path = "$.groups[?(@.group.id==%d)].items[*].id".formatted(group);
        List<Long> before = ids(detail(s, scenario), path);
        assertThat(before).hasSizeGreaterThan(1);

        send(s, put("/api/groups/%d/items/order".formatted(group)), reversed(before).toString(), 204);

        assertThat(ids(detail(s, scenario), path)).isEqualTo(reversed(before));
    }

    @Test
    void accountsKeepTheirNewOrderAndNewOnesGoBelow() throws Exception {
        MockHttpSession s = demo();
        for (String name : List.of("Order B", "Order A")) {
            send(s, post("/api/accounts"), "{\"name\":\"%s\"}".formatted(name), 201);
        }
        List<Long> before = accountIds(s);

        send(s, put("/api/accounts/order"), reversed(before).toString(), 204);
        assertThat(accountIds(s)).isEqualTo(reversed(before));

        send(s, put("/api/accounts/order"), before.subList(1, before.size()).toString(), 400);
        List<Long> foreign = new ArrayList<>(before);
        foreign.set(0, 999_999L);
        send(s, put("/api/accounts/order"), foreign.toString(), 400);
        assertThat(accountIds(s)).isEqualTo(reversed(before));

        // alphabetically first, listed last
        String added = send(s, post("/api/accounts"), "{\"name\":\"0 Order new\"}", 201);
        assertThat(accountIds(s).getLast()).isEqualTo(((Number) JsonPath.read(added, "$.id")).longValue());
    }

    private List<Long> accountIds(MockHttpSession s) throws Exception {
        return ids(mvc.perform(get("/api/accounts").session(s)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$[*].id");
    }

    @Test
    void anIncompleteDoubledOrForeignListIsRefused() throws Exception {
        MockHttpSession s = demo();
        long scenario = copy(s, "Order refused");
        List<Long> groups = ids(detail(s, scenario), NORMAL_GROUPS);
        String url = "/api/scenarios/%d/groups/order".formatted(scenario);

        send(s, put(url), groups.subList(1, groups.size()).toString(), 400);
        List<Long> doubled = new ArrayList<>(groups);
        doubled.set(0, doubled.get(1));
        send(s, put(url), doubled.toString(), 400);
        List<Long> foreign = new ArrayList<>(groups);
        foreign.set(0, 999_999L);
        send(s, put(url), foreign.toString(), 400);
        send(s, put("/api/scenarios/999999/groups/order"), groups.toString(), 404);
        send(s, put("/api/groups/999999/items/order"), "[]", 404);

        assertThat(ids(detail(s, scenario), NORMAL_GROUPS)).isEqualTo(groups);
    }

    @Test
    void savingsPositionsMoveWithinTheirRuleAndFixedOnesArePaidInThatOrder() throws Exception {
        MockHttpSession s = demo();
        long scenario = copy(s, "Order savings");
        send(s, put("/api/scenarios/%d/savings-targets".formatted(scenario)), """
                [{"name":"P","kind":"PRIMARY","emergencyFund":false,"share":0,"amount":10},
                 {"name":"A","kind":"FIXED","emergencyFund":false,"share":0,"amount":1000000},
                 {"name":"B","kind":"FIXED","emergencyFund":false,"share":0,"amount":1000000},
                 {"name":"R","kind":"PERCENT","emergencyFund":false,"share":1}]""", 200);
        List<Long> t = ids(detail(s, scenario), "$.savingsTargets[*].id");
        String url = "/api/scenarios/%d/savings-targets/order".formatted(scenario);

        send(s, put(url), List.of(t.get(0), t.get(2), t.get(1), t.get(3)).toString(), 204);

        List<String> names = JsonPath.read(detail(s, scenario), "$.savingsTargets[*].name");
        assertThat(names).containsExactly("P", "B", "A", "R");
        // B is now first in line and takes everything that is left
        mvc.perform(get("/api/scenarios/%d/calculation".formatted(scenario)).session(s))
                .andExpect(jsonPath("$.result.allocations.A").value(0.0));

        // a percent position cannot move above a fixed one, nor a fixed one above a primary one
        send(s, put(url), List.of(t.get(0), t.get(3), t.get(2), t.get(1)).toString(), 400);
        send(s, put(url), List.of(t.get(2), t.get(0), t.get(1), t.get(3)).toString(), 400);
        send(s, put(url), t.subList(0, 3).toString(), 400);
    }
}
