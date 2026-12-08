package ch.personalbudget;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Target shares through the API, on copies of the demo budget: gross 6000, net 5351.45, net after taxes 4766.45,
 * Fixkosten 1855, necessary sum 2288.34 (Miete 1400, Krankenkasse 400, Strom 15, Lebensmittel 368.34 and the
 * Säule 3a 105), surplus 2288.11.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("dev")
class ShareTargetApiTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    MockMvc mvc;

    private Cookie s;

    private String send(MockHttpServletRequestBuilder r, String body, int expected) throws Exception {
        return mvc.perform(r.cookie(s).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
    }

    private String get(String path) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path).cookie(s))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private long copy(String name) throws Exception {
        s = TestLogin.demo(mvc);
        return id(send(post("/api/scenarios"), "{\"name\":\"%s\"}".formatted(name), 201));
    }

    private static long id(String json) {
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private long groupId(long scenario, String name) throws Exception {
        List<Number> ids = JsonPath.read(get("/api/scenarios/" + scenario),
                "$.groups[?(@.group.name=='%s')].group.id".formatted(name));
        return ids.getFirst().longValue();
    }

    private long itemId(long scenario, String name) throws Exception {
        List<Number> ids = JsonPath.read(get("/api/scenarios/" + scenario),
                "$.groups[*].items[?(@.name=='%s')].id".formatted(name));
        return ids.getFirst().longValue();
    }

    private static String target(int percent, String base, String mode) {
        return "{\"percent\":%d,\"base\":\"%s\",\"mode\":\"%s\",\"pill\":\"WARNINGS\"}".formatted(percent, base, mode);
    }

    /** The check of one group's target after setting it. */
    private Map<String, Object> groupCheck(long scenario, long group, String body) throws Exception {
        send(put("/api/groups/" + group + "/target"), body, 200);
        return JsonPath.read(get("/api/scenarios/" + scenario + "/calculation"), "$.groupTargets['" + group + "']");
    }

    private static Map<String, Object> check(String status, Integer percent) {
        java.util.HashMap<String, Object> m = new java.util.HashMap<>();
        m.put("status", status);
        m.put("percent", percent);
        return m;
    }

    private void deleteScenario(long id) throws Exception {
        mvc.perform(delete("/api/scenarios/" + id).cookie(s).with(csrf()));
    }

    @Test
    void theSparenTargetDefaultsToAtLeast20PercentOfNetAfterTaxesOnTheSurplus() throws Exception {
        long id = copy("Sparziel");
        try {
            long sparen = groupId(id, "Sparen");
            String detail = get("/api/scenarios/" + id);
            assertThat(JsonPath.<List<Map<String, Object>>>read(detail, "$.shareTargets[?(@.groupId==%d)]".formatted(sparen)))
                    .singleElement().satisfies(t -> {
                        assertThat(t).containsEntry("percent", 20).containsEntry("base", "NET_AFTER_TAX")
                                .containsEntry("mode", "AT_LEAST").containsEntry("pill", "ALWAYS");
                    });
            // 2288.11 of 4766.45 = 48.005 %
            assertThat(JsonPath.<Map<String, Object>>read(get("/api/scenarios/" + id + "/calculation"), "$.savingsTarget"))
                    .isEqualTo(check("MET", 48));
            // 50 % is missed, and the share still reads 48
            send(put("/api/groups/" + sparen + "/target"),
                    "{\"percent\":50,\"base\":\"NET_AFTER_TAX\",\"mode\":\"AT_LEAST\",\"pill\":\"ALWAYS\"}", 200);
            assertThat(JsonPath.<Map<String, Object>>read(get("/api/scenarios/" + id + "/calculation"), "$.savingsTarget"))
                    .isEqualTo(check("MISSED", 48));
            // removed completely: nothing is checked
            send(delete("/api/groups/" + sparen + "/target"), "", 204);
            assertThat(JsonPath.<Object>read(get("/api/scenarios/" + id + "/calculation"), "$.savingsTarget")).isNull();
        } finally {
            deleteScenario(id);
        }
    }

    @Test
    void aGroupIsMeasuredByTheSumOfItsPositionsAgainstEachBase() throws Exception {
        long id = copy("Vier Basen");
        try {
            long fix = groupId(id, "Fixkosten");
            // 1855 of gross 6000 = 30.92 %: at most 30 is missed and reads 31, at most 31 is met
            assertThat(groupCheck(id, fix, target(30, "GROSS", "AT_MOST"))).isEqualTo(check("MISSED", 31));
            assertThat(groupCheck(id, fix, target(31, "GROSS", "AT_MOST"))).isEqualTo(check("MET", 31));
            // of net 5351.45 = 34.66 %: at least 35 is missed and reads 34
            assertThat(groupCheck(id, fix, target(35, "NET", "AT_LEAST"))).isEqualTo(check("MISSED", 34));
            assertThat(groupCheck(id, fix, target(34, "NET", "AT_LEAST"))).isEqualTo(check("MET", 34));
            // of net after taxes 4766.45 = 38.92 %
            assertThat(groupCheck(id, fix, target(39, "NET_AFTER_TAX", "AT_MOST"))).isEqualTo(check("MET", 39));
            assertThat(groupCheck(id, fix, target(38, "NET_AFTER_TAX", "AT_MOST"))).isEqualTo(check("MISSED", 39));
            // of the necessary sum 2288.34 = 81.06 %
            assertThat(groupCheck(id, fix, target(81, "NECESSARY", "AT_LEAST"))).isEqualTo(check("MET", 81));
            assertThat(groupCheck(id, fix, target(82, "NECESSARY", "AT_LEAST"))).isEqualTo(check("MISSED", 81));
        } finally {
            deleteScenario(id);
        }
    }

    @Test
    void aPositionIsMeasuredByItsOwnAmountAndExactlyOnTargetIsMet() throws Exception {
        long id = copy("Position");
        try {
            long other = groupId(id, "Weiteres");
            long item = id(send(post("/api/groups/" + other + "/items"), "{\"name\":\"Hobby\",\"amount\":600}", 201));
            send(put("/api/items/" + item + "/target"), target(10, "GROSS", "AT_LEAST"), 200);
            assertThat(JsonPath.<Map<String, Object>>read(get("/api/scenarios/" + id + "/calculation"),
                    "$.itemTargets['" + item + "']")).isEqualTo(check("MET", 10));
            send(put("/api/items/" + item + "/target"), target(10, "GROSS", "AT_MOST"), 200);
            assertThat(JsonPath.<Map<String, Object>>read(get("/api/scenarios/" + id + "/calculation"),
                    "$.itemTargets['" + item + "']")).isEqualTo(check("MET", 10));
            // the group's own target is checked on its own: it does not change the position's
            send(put("/api/groups/" + other + "/target"), target(1, "GROSS", "AT_MOST"), 200);
            String calc = get("/api/scenarios/" + id + "/calculation");
            assertThat(JsonPath.<Map<String, Object>>read(calc, "$.groupTargets['" + other + "']"))
                    .isEqualTo(check("MISSED", 11));
            assertThat(JsonPath.<Map<String, Object>>read(calc, "$.itemTargets['" + item + "']"))
                    .isEqualTo(check("MET", 10));

            send(delete("/api/items/" + item + "/target"), "", 204);
            assertThat(JsonPath.<Map<String, Object>>read(get("/api/scenarios/" + id + "/calculation"), "$.itemTargets"))
                    .doesNotContainKey(String.valueOf(item));
        } finally {
            deleteScenario(id);
        }
    }

    @Test
    void whatIsNotCountedIsNotChecked() throws Exception {
        long id = copy("Abgeschaltet");
        try {
            long fix = groupId(id, "Fixkosten");
            long miete = itemId(id, "Miete");
            long abo = itemId(id, "Abo");
            send(put("/api/groups/" + fix + "/target"), target(10, "GROSS", "AT_MOST"), 200);
            send(put("/api/items/" + miete + "/target"), target(10, "GROSS", "AT_MOST"), 200);
            send(put("/api/items/" + abo + "/target"), target(10, "GROSS", "AT_MOST"), 200);
            send(put("/api/groups/" + fix), "{\"name\":\"Fixkosten\",\"active\":false}", 200);
            send(put("/api/items/" + abo), "{\"name\":\"Abo\",\"amount\":60,\"timesPerYear\":4,\"active\":false}", 200);
            String calc = get("/api/scenarios/" + id + "/calculation");
            assertThat(JsonPath.<Map<String, Object>>read(calc, "$.groupTargets")).isEmpty();
            assertThat(JsonPath.<Map<String, Object>>read(calc, "$.itemTargets")).isEmpty();
            // the targets themselves stay
            assertThat(JsonPath.<List<Object>>read(get("/api/scenarios/" + id), "$.shareTargets")).hasSize(4);
        } finally {
            deleteScenario(id);
        }
    }

    @Test
    void withoutTaxOnlyNetAfterTaxesAndTheSavingsWait() throws Exception {
        long id = copy("Ohne Steuer");
        try {
            long fix = groupId(id, "Fixkosten");
            long miete = itemId(id, "Miete");
            send(put("/api/groups/" + fix + "/target"), target(39, "NET_AFTER_TAX", "AT_MOST"), 200);
            send(put("/api/items/" + miete + "/target"), target(30, "GROSS", "AT_MOST"), 200);
            String calc = get("/api/scenarios/" + id + "/calculation/without-tax");
            assertThat(JsonPath.<Map<String, Object>>read(calc, "$.savingsTarget")).isEqualTo(check("PENDING", null));
            assertThat(JsonPath.<Map<String, Object>>read(calc, "$.groupTargets['" + fix + "']"))
                    .isEqualTo(check("PENDING", null));
            // 1400 of 6000 = 23.33 %
            assertThat(JsonPath.<Map<String, Object>>read(calc, "$.itemTargets['" + miete + "']"))
                    .isEqualTo(check("MET", 24));
        } finally {
            deleteScenario(id);
        }
    }

    @Test
    void duplicatingABudgetCopiesItsTargets() throws Exception {
        long id = copy("Original");
        long copied = -1;
        try {
            send(put("/api/groups/" + groupId(id, "Leben") + "/target"), target(15, "NET", "AT_MOST"), 200);
            send(put("/api/items/" + itemId(id, "Miete") + "/target"), target(25, "GROSS", "AT_MOST"), 200);
            copied = id(send(post("/api/scenarios"), "{\"name\":\"Kopie\",\"copyFromId\":%d}".formatted(id), 201));
            String detail = get("/api/scenarios/" + copied);
            assertThat(JsonPath.<List<Object>>read(detail, "$.shareTargets[?(@.groupId==%d && @.percent==15)]"
                    .formatted(groupId(copied, "Leben")))).hasSize(1);
            assertThat(JsonPath.<List<Object>>read(detail, "$.shareTargets[?(@.itemId==%d && @.percent==25)]"
                    .formatted(itemId(copied, "Miete")))).hasSize(1);
            assertThat(JsonPath.<List<Object>>read(detail, "$.shareTargets[?(@.groupId==%d && @.percent==20)]"
                    .formatted(groupId(copied, "Sparen")))).hasSize(1);
            // changing the copy leaves the original alone
            send(delete("/api/items/" + itemId(copied, "Miete") + "/target"), "", 204);
            assertThat(JsonPath.<List<Object>>read(get("/api/scenarios/" + id), "$.shareTargets")).hasSize(3);
        } finally {
            deleteScenario(id);
            if (copied > 0) {
                deleteScenario(copied);
            }
        }
    }

    @Test
    void onlyWholePercentagesAndNoTargetsInsideSparen() throws Exception {
        long id = copy("Ungueltig");
        try {
            long fix = groupId(id, "Fixkosten");
            send(put("/api/groups/" + fix + "/target"),
                    "{\"percent\":12.5,\"base\":\"GROSS\",\"mode\":\"AT_MOST\",\"pill\":\"ALWAYS\"}", 400);
            send(put("/api/groups/" + fix + "/target"),
                    "{\"percent\":1000,\"base\":\"GROSS\",\"mode\":\"AT_MOST\",\"pill\":\"ALWAYS\"}", 400);
            send(put("/api/groups/" + fix + "/target"),
                    "{\"percent\":10,\"base\":\"OTHER\",\"mode\":\"AT_MOST\",\"pill\":\"ALWAYS\"}", 400);
            long sparen = groupId(id, "Sparen");
            long own = id(send(post("/api/groups/" + sparen + "/items"),
                    "{\"name\":\"Eigenes\",\"amount\":50,\"savingsSlot\":\"SECONDARY\"}", 201));
            assertThat(send(put("/api/items/" + own + "/target"), target(10, "GROSS", "AT_MOST"), 400))
                    .contains("NO_TARGET_IN_SAVINGS");
        } finally {
            deleteScenario(id);
        }
    }
}
