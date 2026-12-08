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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Formulas in budget amounts through the API. Each test works on its own copy of the demo budget: Fixkosten (Miete
 * 1400, Krankenkasse 400, Hausrat 480 a year, Strom 360 a year shared by 2 = 1855 a month), Leben, Weiteres (Abo
 * 60 a quarter = 20 a month).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("dev")
class FormulaApiTest {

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

    private String formulaOf(long scenario, long item) throws Exception {
        List<String> f = JsonPath.read(get("/api/scenarios/" + scenario), "$.groups[*].items[?(@.id==%d)].formula".formatted(item));
        return f.getFirst();
    }

    private static String item(String name, String formula, int times, String kind) {
        return """
                {"name":"%s","amount":0,"timesPerYear":%d,"kind":"%s","formula":"%s"}""".formatted(name, times, kind, formula);
    }

    private static String item(String name, String formula) {
        return item(name, formula, 12, "FIXED");
    }

    private long addFormula(long group, String name, String formula) throws Exception {
        return id(send(post("/api/groups/%d/items".formatted(group)), item(name, formula), 201));
    }

    private String refused(MockHttpServletRequestBuilder r, String body, int status, String code) throws Exception {
        String json = send(r, body, status);
        assertThat((String) JsonPath.read(json, "$.detail")).isEqualTo(code);
        return json;
    }

    private Number monthly(long scenario, long item) throws Exception {
        return JsonPath.read(get("/api/scenarios/%d/calculation".formatted(scenario)), "$.itemMonthly['%d']".formatted(item));
    }

    @Test
    void aFormulaIsSavedShownAndCalculatedAndFollowsARename() throws Exception {
        long scenario = copy("Formel rechnen");
        long other = groupId(scenario, "Weiteres");
        long puffer = addFormula(other, "Puffer", "Fixkosten - Miete + abo");

        assertThat(formulaOf(scenario, puffer)).isEqualTo("fixkosten - miete + abo");
        assertThat(monthly(scenario, puffer).doubleValue()).isEqualTo(475.0);

        // the budget lists what a formula can use, Sparen not
        String detail = get("/api/scenarios/" + scenario);
        List<String> variables = JsonPath.read(detail, "$.variables[*].variable");
        assertThat(variables).startsWith("fixkosten", "miete", "krankenkasse", "hausrat", "strom", "leben")
                .contains("puffer").doesNotContain("sparen");
        List<String> types = JsonPath.read(detail, "$.variables[?(@.variable=='puffer')].type");
        assertThat(types).containsExactly("ITEM");

        // renaming the group changes the variable in the formula, not the result
        long fix = groupId(scenario, "Fixkosten");
        send(put("/api/groups/" + fix), "{\"name\":\"Wohnen & Fix\"}", 200);
        assertThat(formulaOf(scenario, puffer)).isEqualTo("wohnen_fix - miete + abo");
        assertThat(monthly(scenario, puffer).doubleValue()).isEqualTo(475.0);

        // switching a position off counts it as 0 (only the base budget has no switches; this is a copy)
        long abo = itemId(scenario, "Abo");
        send(put("/api/items/" + abo), """
                {"name":"Abo","amount":60,"timesPerYear":4,"kind":"FIXED","active":false}""", 200);
        assertThat(monthly(scenario, puffer).doubleValue()).isEqualTo(455.0);

        // a change that sends no formula keeps it
        send(put("/api/items/" + puffer), """
                {"name":"Puffer neu","amount":0,"timesPerYear":12,"kind":"FIXED","essential":true}""", 200);
        assertThat(formulaOf(scenario, puffer)).isEqualTo("wohnen_fix - miete + abo");

        // an empty formula makes it a plain amount again
        send(put("/api/items/" + puffer), """
                {"name":"Puffer neu","amount":12,"timesPerYear":12,"kind":"FIXED","formula":""}""", 200);
        assertThat(formulaOf(scenario, puffer)).isNull();
        assertThat(monthly(scenario, puffer).doubleValue()).isEqualTo(12.0);
    }

    @Test
    void aNegativeResultCountsZeroWithAWarning() throws Exception {
        long scenario = copy("Formel negativ");
        long minus = addFormula(groupId(scenario, "Weiteres"), "Minus", "miete - 2000");

        String calc = get("/api/scenarios/%d/calculation".formatted(scenario));
        assertThat(((Number) JsonPath.read(calc, "$.itemMonthly['%d']".formatted(minus))).doubleValue()).isZero();
        assertThat((String) JsonPath.read(calc, "$.formulaProblems['%d']".formatted(minus))).isEqualTo("FORMULA_NEGATIVE");
        assertThat((List<String>) JsonPath.read(calc, "$.warnings")).contains("FORMULA_PROBLEMS");
    }

    @Test
    void wrongFormulasAreRefusedAndNothingIsSaved() throws Exception {
        long scenario = copy("Formel falsch");
        long fix = groupId(scenario, "Fixkosten");
        String path = "/api/groups/%d/items".formatted(fix);

        String unknown = refused(post(path), item("X", "200 - streaming"), 400, "FORMULA_UNKNOWN_NAME");
        assertThat((String) JsonPath.read(unknown, "$.params.word")).isEqualTo("streaming");
        refused(post(path), item("X", "200 -"), 400, "FORMULA_SYNTAX");
        refused(post(path), item("X", "miete / 0"), 400, "FORMULA_DIVISION_BY_ZERO");
        String circle = refused(post(path), item("Handy", "fixkosten * 0.1"), 400, "FORMULA_CIRCLE");
        assertThat((String) JsonPath.read(circle, "$.params.chain")).isEqualTo("handy → fixkosten → handy");
        refused(post(path), item("X", "miete", 1, "FIXED"), 400, "FORMULA_MONTHLY_ONLY");
        refused(post(path), item("X", "miete", 12, "PER_WEEK"), 400, "FORMULA_KIND");
        long sparen = groupId(scenario, "Sparen");
        refused(post("/api/groups/%d/items".formatted(sparen)), item("X", "miete"), 400, "FORMULA_NOT_IN_SAVINGS");
        assertThat((List<?>) JsonPath.read(get("/api/scenarios/" + scenario), "$.groups[*].items[?(@.name=='X')]")).isEmpty();

        // a longer circle: Leben uses Weiteres, then Abo (in Weiteres) uses Leben
        long life = groupId(scenario, "Leben");
        addFormula(life, "Rest", "weiteres / 2");
        long abo = itemId(scenario, "Abo");
        String longer = refused(put("/api/items/" + abo), item("Abo", "leben + 1"), 400, "FORMULA_CIRCLE");
        assertThat((String) JsonPath.read(longer, "$.params.chain")).isEqualTo("abo → leben → rest → weiteres → abo");

        // a formula position keeps its monthly interval
        long ok = addFormula(life, "Ok", "miete / 2");
        refused(put("/api/items/" + ok), """
                {"name":"Ok","amount":0,"timesPerYear":1,"kind":"FIXED"}""", 400, "FORMULA_MONTHLY_ONLY");
    }

    @Test
    void namesGiveVariablesOfTheirOwn() throws Exception {
        long scenario = copy("Formel Namen");
        String taken = refused(post("/api/scenarios/%d/groups".formatted(scenario)), "{\"name\":\"MIETE\"}", 409, "NAME_TAKEN");
        assertThat((String) JsonPath.read(taken, "$.params.name")).isEqualTo("Miete");
        long fix = groupId(scenario, "Fixkosten");
        refused(post("/api/groups/%d/items".formatted(fix)), "{\"name\":\"FIXKOSTEN\",\"amount\":1}", 409, "NAME_TAKEN");
        refused(post("/api/groups/%d/items".formatted(fix)), "{\"name\":\"Netto\",\"amount\":1}", 409, "NAME_RESERVED");
        refused(post("/api/groups/%d/items".formatted(fix)), "{\"name\":\"2024\",\"amount\":1}", 400, "NAME_NEEDS_LETTER");
        long miete = itemId(scenario, "Miete");
        refused(put("/api/items/" + miete), "{\"name\":\"Strom\",\"amount\":1}", 409, "NAME_TAKEN");
        // another spelling of its own name is fine
        send(put("/api/items/" + miete), "{\"name\":\"MIETE\",\"amount\":1400}", 200);
        // the Sparen group has no variables: its positions may repeat names
        long sparen = groupId(scenario, "Sparen");
        send(post("/api/groups/%d/items".formatted(sparen)), "{\"name\":\"Miete\",\"amount\":1}", 201);
    }

    @Test
    void deletingWhatAFormulaUsesIsBlocked() throws Exception {
        long scenario = copy("Formel löschen");
        long other = groupId(scenario, "Weiteres");
        addFormula(other, "Puffer", "fixkosten - miete + abo");

        long miete = itemId(scenario, "Miete");
        String blocked = refused(delete("/api/items/" + miete), "", 409, "IN_USE_BY_FORMULA");
        assertThat((List<String>) JsonPath.read(blocked, "$.params.formulas")).containsExactly("Puffer: fixkosten - miete + abo");
        refused(delete("/api/groups/" + groupId(scenario, "Fixkosten")), "", 409, "IN_USE_BY_FORMULA");
        // Abo is used only by a formula in its own group, which goes with it
        send(delete("/api/groups/" + other), "", 204);
        send(delete("/api/items/" + miete), "", 204);
    }

    @Test
    void aDuplicatedBudgetUsesItsOwnGroupsAndPositions() throws Exception {
        long scenario = copy("Formel Original");
        long puffer = addFormula(groupId(scenario, "Weiteres"), "Puffer", "fixkosten - miete");
        long copy = id(send(post("/api/scenarios"), "{\"name\":\"Formel Kopie\",\"copyFromId\":%d}".formatted(scenario), 201));
        long copiedPuffer = itemId(copy, "Puffer");
        assertThat(formulaOf(copy, copiedPuffer)).isEqualTo("fixkosten - miete");

        // the copy's Miete changes the copy only
        long copiedMiete = itemId(copy, "Miete");
        send(put("/api/items/" + copiedMiete), "{\"name\":\"Wohnung\",\"amount\":1000}", 200);
        assertThat(formulaOf(copy, copiedPuffer)).isEqualTo("fixkosten - wohnung");
        assertThat(formulaOf(scenario, puffer)).isEqualTo("fixkosten - miete");
        assertThat(monthly(copy, copiedPuffer).doubleValue()).isEqualTo(455.0);
        assertThat(monthly(scenario, puffer).doubleValue()).isEqualTo(455.0);
    }
}
