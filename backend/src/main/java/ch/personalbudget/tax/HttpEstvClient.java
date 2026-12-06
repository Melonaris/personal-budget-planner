package ch.personalbudget.tax;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Talks to the public ESTV calculator over HTTPS. The base URL is configurable so tests can use a fake server. */
@Component
public class HttpEstvClient implements EstvClient {

    private static final String OPERATION_PATH = "/delegate/ost-integration/v1/lg-proxy/operation/c3b67379_ESTV/";

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final JsonMapper json = JsonMapper.builder().build();
    private final String baseUrl;

    public HttpEstvClient(@Value("${app.estv.base-url:https://swisstaxcalculator.estv.admin.ch}") String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    @Override
    public List<Location> searchLocation(String search, int taxYear) throws EstvException {
        ObjectNode body = json.createObjectNode();
        body.put("Search", search);
        body.put("Language", 1); // 1 = German
        body.put("TaxYear", taxYear);
        JsonNode response = post("API_searchLocation", body);
        List<Location> result = new ArrayList<>();
        for (JsonNode l : response) {
            result.add(new Location(l.path("TaxLocationID").asString(""), l.path("City").asString(""),
                    l.path("Canton").asString(""), l.path("ZipCode").asString("")));
        }
        return result;
    }

    @Override
    public TaxResult calculate(TaxRequest r) throws EstvException {
        ObjectNode body = json.createObjectNode();
        body.putNull("SimKey");
        body.put("TaxYear", r.taxYear());
        body.put("TaxLocationID", Long.parseLong(r.locationId()));
        body.put("Relationship", r.relationship());
        body.put("Confession1", r.confession1());
        ArrayNode children = body.putArray("Children");
        for (int age : r.childAges()) {
            children.addObject().put("Age", age);
        }
        body.put("Age1", r.age1());
        body.put("RevenueType1", 2); // 2 = net income
        body.put("Revenue1", r.netIncome1());
        body.put("Fortune", r.wealth());
        body.put("Confession2", r.confession2());
        body.put("Age2", r.age2());
        body.put("RevenueType2", r.netIncome2().signum() > 0 ? 2 : 0);
        body.put("Revenue2", r.netIncome2());
        body.putArray("Budget");
        JsonNode response = post("API_calculateDetailedTaxes", body);
        if (!response.path("TotalNetTax").isNumber()) {
            throw new EstvException("Unexpected answer of the tax calculator");
        }
        BigDecimal net = response.get("TotalNetTax").decimalValue();
        BigDecimal gross = response.path("TotalTax").isNumber() ? response.get("TotalTax").decimalValue() : net;
        // all zero = the year is not published yet (a real income of this size is never tax free)
        BigDecimal wealthTax = BigDecimal.ZERO;
        for (String part : new String[]{"FortuneTaxCanton", "FortuneTaxCity", "FortuneTaxChurch"}) {
            if (response.path(part).isNumber()) {
                wealthTax = wealthTax.add(response.get(part).decimalValue());
            }
        }
        return new TaxResult(net, net.signum() != 0 || gross.signum() != 0, wealthTax);
    }

    private JsonNode post(String operation, ObjectNode body) throws EstvException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + OPERATION_PATH + operation))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("User-Agent", "personal-budget-planner")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new EstvException("Tax calculator not reachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EstvException("Interrupted", e);
        }
        int status = response.statusCode();
        if (status == 429 || status == 503) {
            throw new TooManyRequests("Tax calculator answered " + status,
                    response.headers().firstValue("Retry-After").map(HttpEstvClient::seconds).orElse(0L));
        }
        if (status != 200) {
            throw new EstvException("Tax calculator answered HTTP " + status);
        }
        JsonNode parsed;
        try {
            parsed = json.readTree(response.body());
        } catch (RuntimeException e) {
            throw new EstvException("Unreadable answer of the tax calculator", e);
        }
        if (!parsed.has("response")) {
            throw new EstvException("Unexpected answer of the tax calculator");
        }
        return parsed.get("response");
    }

    private static long seconds(String retryAfter) {
        try {
            return Math.max(0, Long.parseLong(retryAfter.trim()));
        } catch (NumberFormatException e) {
            return 0; // a date format is not worth parsing: fall back to our own backoff
        }
    }

}
