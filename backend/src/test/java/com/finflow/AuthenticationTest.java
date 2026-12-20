package com.finflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.CookieManager;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "finflow.auth.secure-cookie=false", "finflow.auth.development-otp=823417"
})
@ActiveProfiles("dev")
@EnabledIfEnvironmentVariable(named = "FINFLOW_RUN_MYSQL_TESTS", matches = "true")
class AuthenticationTest {
    private static final String MARKET_USERNAME = "market-" + UUID.randomUUID().toString().substring(0, 8);
    private static final String INSTRUMENT = "NSE_EQ|INE002A01018";
    private static final AtomicReference<String> quotePrice = new AtomicReference<>("125.01");
    private static HttpServer provider;

    @DynamicPropertySource
    static void marketProperties(DynamicPropertyRegistry registry) throws java.io.IOException {
        provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/v2/instruments/search", request -> {
            try (request) {
                if (!"Bearer integration-fixture".equals(request.getRequestHeaders().getFirst("Authorization"))
                        || !request.getRequestURI().getQuery().contains("query=Reliance")) {
                    request.sendResponseHeaders(403, -1);
                    return;
                }
                byte[] payload = ("""
                        {"status":"success","data":[
                          {"instrument_key":"%s","trading_symbol":"RELIANCE","name":"Reliance Industries"},
                          {"instrument_key":"NSE_FO|123","trading_symbol":"FUTURE"}]}
                        """.formatted(INSTRUMENT)).getBytes(StandardCharsets.UTF_8);
                request.getResponseHeaders().set("Content-Type", "application/json");
                request.sendResponseHeaders(200, payload.length);
                request.getResponseBody().write(payload);
            }
        });
        provider.createContext("/v3/market-quote/quotes", request -> {
            try (request) {
                String price = quotePrice.get();
                boolean authorized = "Bearer integration-fixture".equals(request.getRequestHeaders().getFirst("Authorization"))
                        && ("instrument_key=" + INSTRUMENT).equals(request.getRequestURI().getQuery());
                if (!authorized || price == null) {
                    request.sendResponseHeaders(503, -1);
                    return;
                }
                byte[] payload = ("""
                        {"status":"success","data":{"NSE_EQ:FIXTURE":{
                          "instrument_token":"%s","last_price":%s,"last_trade_time":"%d"}}}
                        """.formatted(INSTRUMENT, price, Instant.now().toEpochMilli())).getBytes(StandardCharsets.UTF_8);
                request.getResponseHeaders().set("Content-Type", "application/json");
                request.sendResponseHeaders(200, payload.length);
                request.getResponseBody().write(payload);
            }
        });
        provider.start();
        registry.add("finflow.market.upstox-base-url", () -> "http://127.0.0.1:" + provider.getAddress().getPort());
        registry.add("finflow.market.upstox-access-token", () -> "integration-fixture");
        registry.add("finflow.market.upstox-username", () -> MARKET_USERNAME);
    }

    @AfterAll
    static void stopProvider() {
        if (provider != null) provider.stop(0);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper json;

    private final CookieManager cookies = new CookieManager();
    private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies)
            .connectTimeout(Duration.ofSeconds(5)).build();

    @Test
    void registrationLoginRotationAndReplayRevokeTheSession() throws Exception {
        var account = newAccount();
        assertThat(send("POST", "/register", account, null, null).statusCode()).isEqualTo(403);
        JsonNode csrf = body(send("GET", "/csrf", null, null, null));
        var registration = send("POST", "/register", account, csrf, null);
        assertThat(registration.statusCode()).isEqualTo(201);
        assertThat(registration.headers().firstValue("Set-Cookie").orElseThrow()).contains("HttpOnly", "SameSite=Strict");
        assertThat(send("POST", "/register", account, csrf, null).statusCode()).isEqualTo(409);

        var login = send("POST", "/login",
                Map.of("identifier", account.get("email"), "password", account.get("password")), csrf, null);
        assertThat(login.statusCode()).isEqualTo(200);
        var oldRefresh = cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("finflow_refresh")).findFirst().orElseThrow();
        var rotation = send("POST", "/refresh", null, csrf, null);
        assertThat(rotation.statusCode()).isEqualTo(200);
        String access = body(rotation).get("accessToken").asText();
        assertThat(send("GET", "/me", null, null, access).statusCode()).isEqualTo(200);

        csrf = body(send("GET", "/csrf", null, null, null));
        var csrfCookie = cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow();
        var replay = HttpRequest.newBuilder(uri("/refresh"))
                .timeout(Duration.ofSeconds(10))
                .header("Cookie", "finflow_refresh=" + oldRefresh.getValue() + "; XSRF-TOKEN=" + csrfCookie.getValue())
                .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                .POST(HttpRequest.BodyPublishers.noBody()).build();
        assertThat(HttpClient.newHttpClient().send(replay, HttpResponse.BodyHandlers.ofString()).statusCode())
                .isEqualTo(401);
        assertThat(send("GET", "/me", null, null, access).statusCode()).isEqualTo(401);

        var renewed = send("POST", "/login",
                Map.of("identifier", account.get("username"), "password", account.get("password")), csrf, null);
        assertThat(renewed.statusCode()).isEqualTo(200);
        assertThat(send("POST", "/logout", null, csrf, null).statusCode()).isEqualTo(204);
        assertThat(send("GET", "/me", null, null, body(renewed).get("accessToken").asText()).statusCode())
                .isEqualTo(401);
    }

    @Test
    void recoveryRejectsInvalidCodesAndRevokesSessionsAfterReset() throws Exception {
        var account = newAccount();
        JsonNode csrf = body(send("GET", "/csrf", null, null, null));
        var registration = send("POST", "/register", account, csrf, null);
        assertThat(registration.statusCode()).isEqualTo(201);
        String access = body(registration).get("accessToken").asText();

        var recovery = Map.of("email", account.get("email").toUpperCase(java.util.Locale.ROOT));
        assertThat(send("POST", "/forgot-password", recovery, csrf, null).statusCode()).isEqualTo(202);
        var wrongAccount = Map.of("email", "unregistered@example.invalid");
        assertThat(send("POST", "/forgot-password", wrongAccount, csrf, null).statusCode()).isEqualTo(202);
        assertThat(send("POST", "/verify-otp", Map.of("email", wrongAccount.get("email"), "otp", "823417"), csrf, null)
                .statusCode()).isEqualTo(400);
        var wrong = Map.of("email", account.get("email"), "otp", "000000");
        assertThat(send("POST", "/verify-otp", wrong, csrf, null).statusCode()).isEqualTo(400);

        var right = Map.of("email", account.get("email"), "otp", "823417");
        var verification = send("POST", "/verify-otp", right, csrf, null);
        assertThat(verification.statusCode()).isEqualTo(200);
        assertThat(send("POST", "/verify-otp", right, csrf, null).statusCode()).isEqualTo(400);
        var reset = Map.of("resetToken", body(verification).get("resetToken").asText(),
                "password", "new-integration-password", "confirmPassword", "new-integration-password");
        assertThat(send("POST", "/reset-password", reset, csrf, null).statusCode()).isEqualTo(204);
        assertThat(send("POST", "/reset-password", reset, csrf, null).statusCode()).isEqualTo(400);
        assertThat(send("GET", "/me", null, null, access).statusCode()).isEqualTo(401);
        assertThat(send("POST", "/login",
                Map.of("identifier", account.get("username"), "password", account.get("password")), csrf, null)
                .statusCode()).isEqualTo(401);
        assertThat(send("POST", "/login",
                Map.of("identifier", account.get("username"), "password", reset.get("password")), csrf, null)
                .statusCode()).isEqualTo(200);
    }



    @Test
    void transactionsAreOwnerScopedAndFeedExactDashboardTotals() throws Exception {
        JsonNode csrf = body(send("GET", "/csrf", null, null, null));
        var marketAccount = new java.util.HashMap<>(newAccount());
        marketAccount.put("username", MARKET_USERNAME);
        var first = send("POST", "/register", marketAccount, csrf, null);
        var other = send("POST", "/register", newAccount(), csrf, null);
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(other.statusCode()).isEqualTo(201);
        String owner = body(first).get("accessToken").asText();
        String stranger = body(other).get("accessToken").asText();

        var today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).toString();
        var income = Map.of("amount", "1000.11", "type", "INCOME", "category", "SALARY",
                "description", "Salary", "transactionDate", today, "paymentMethod", "BANK_TRANSFER");
        var expense = Map.of("amount", "100.09", "type", "EXPENSE", "category", "FOOD",
                "description", "Lunch", "transactionDate", today, "paymentMethod", "CARD", "notes", "Office");
        assertThat(finance("POST", "/transactions", income, owner).statusCode()).isEqualTo(201);
        assertThat(finance("PUT", "/budgets",
                Map.of("amount", "125.00", "category", "FOOD", "month", today.substring(0, 7)), owner)
                .statusCode()).isEqualTo(200);
        var created = finance("POST", "/transactions", expense, owner);
        assertThat(created.statusCode()).isEqualTo(201);
        String resource = "/transactions/" + body(created).get("id").asLong();
        assertThat(finance("GET", resource, null, stranger).statusCode()).isEqualTo(404);
        assertThat(finance("PUT", resource, expense, stranger).statusCode()).isEqualTo(404);
        assertThat(finance("DELETE", resource, null, stranger).statusCode()).isEqualTo(404);
        assertThat(body(finance("GET", "/transactions?type=EXPENSE&query=Office&size=1", null, owner))
                .get("totalElements").asInt()).isEqualTo(1);
        assertThat(body(finance("GET", "/transactions", null, stranger)).get("totalElements").asInt()).isZero();
        var dashboard = body(finance("GET", "/dashboard?period=MONTH", null, owner));
        assertThat(dashboard.get("balance").decimalValue()).isEqualByComparingTo("900.02");
        assertThat(dashboard.get("expenseCategories").get(0).get("category").asText()).isEqualTo("Food");
        assertThat(body(finance("GET", "/notifications", null, owner)).size()).isEqualTo(1);
        assertThat(body(finance("GET", "/notifications", null, stranger)).size()).isZero();

        var changed = new java.util.HashMap<>(expense);
        changed.put("amount", "125.11");
        assertThat(finance("PUT", resource, changed, owner).statusCode()).isEqualTo(200);
        assertThat(body(finance("GET", "/dashboard?period=WEEK", null, owner))
                .get("balance").decimalValue()).isEqualByComparingTo("875.00");
        var alerts = body(finance("GET", "/notifications", null, owner));
        assertThat(alerts.size()).isEqualTo(2);
        String notification = "/notifications/" + alerts.get(0).get("id").asLong() + "/read";
        assertThat(finance("PATCH", notification, null, stranger).statusCode()).isEqualTo(404);
        assertThat(finance("PATCH", notification, null, owner).statusCode()).isEqualTo(204);
        assertThat(finance("PUT", resource, changed, owner).statusCode()).isEqualTo(200);
        assertThat(body(finance("GET", "/notifications", null, owner)).size()).isEqualTo(2);
        assertThat(finance("DELETE", resource, null, owner).statusCode()).isEqualTo(204);
        assertThat(finance("GET", resource, null, owner).statusCode()).isEqualTo(404);

        var goal = Map.of("name", "Emergency fund", "targetAmount", "1000.00", "initialSaved", "100.00",
                "targetDate", java.time.LocalDate.parse(today).plusMonths(1).toString());
        var newGoal = finance("POST", "/goals", goal, owner);
        assertThat(newGoal.statusCode()).isEqualTo(201);
        String goalPath = "/goals/" + body(newGoal).get("id").asLong();
        String contributions = goalPath + "/contributions";
        var contribution = Map.of("amount", "200.11");
        assertThat(finance("POST", contributions, contribution, stranger).statusCode()).isEqualTo(404);
        assertThat(finance("GET", contributions, null, stranger).statusCode()).isEqualTo(404);
        assertThat(finance("DELETE", goalPath, null, stranger).statusCode()).isEqualTo(404);
        var contributed = finance("POST", contributions, contribution, owner);
        assertThat(contributed.statusCode()).isEqualTo(200);
        assertThat(body(contributed).get("saved").decimalValue()).isEqualByComparingTo("300.11");
        assertThat(body(contributed).get("remaining").decimalValue()).isEqualByComparingTo("699.89");
        assertThat(body(contributed).get("monthlyRequired").decimalValue()).isEqualByComparingTo("349.95");
        assertThat(body(finance("GET", "/goals", null, stranger)).isEmpty()).isTrue();
        assertThat(body(finance("GET", contributions, null, owner)).size()).isEqualTo(2);
        var edited = new java.util.HashMap<>(goal);
        edited.put("targetAmount", "1200.00");
        var updated = finance("PUT", goalPath, edited, owner);
        assertThat(updated.statusCode()).isEqualTo(200);
        assertThat(body(updated).get("saved").decimalValue()).isEqualByComparingTo("300.11");
        var funded = body(finance("GET", "/dashboard", null, owner));
        assertThat(funded.get("availableBalance").decimalValue()).isEqualByComparingTo("700.00");
        assertThat(funded.get("balance").decimalValue()).isEqualByComparingTo("1000.11");
        assertThat(funded.get("expenses").decimalValue()).isEqualByComparingTo("0");
        assertThat(finance("POST", contributions, Map.of("amount", "700.01"), owner).statusCode()).isEqualTo(409);
        String withdrawals = goalPath + "/withdrawals";
        assertThat(finance("POST", withdrawals, contribution, stranger).statusCode()).isEqualTo(404);
        assertThat(finance("POST", withdrawals, Map.of("amount", "301"), owner).statusCode()).isEqualTo(409);
        var withdrawn = body(finance("POST", withdrawals, contribution, owner));
        assertThat(withdrawn.get("saved").decimalValue()).isEqualByComparingTo("100");
        assertThat(body(finance("GET", "/dashboard", null, owner)).get("availableBalance").decimalValue())
                .isEqualByComparingTo("900.11");
        assertThat(finance("DELETE", goalPath, null, owner).statusCode()).isEqualTo(204);
        assertThat(body(finance("GET", "/dashboard", null, owner)).get("availableBalance").decimalValue())
                .isEqualByComparingTo("1000.11");
        assertThat(body(finance("GET", "/goals/transfers", null, owner)).size()).isEqualTo(4);
        assertThat(finance("GET", contributions, null, owner).statusCode()).isEqualTo(404);

        var holding = Map.of("name", "Index fund", "type", "MUTUAL_FUNDS",
                "investedAmount", "1000.25", "marketValue", "1250.25", "purchaseDate", today,
                "quantity", "7.125", "notes", "Manual valuation");
        var createdHolding = finance("POST", "/investments", holding, owner);
        assertThat(createdHolding.statusCode()).isEqualTo(201);
        var position = body(createdHolding);
        assertThat(position.get("profitLoss").decimalValue()).isEqualByComparingTo("250.00");
        assertThat(position.get("returnPercentage").decimalValue()).isEqualByComparingTo("24.99");
        assertThat(position.get("valuationSource").asText()).isEqualTo("MANUAL");
        String holdingPath = "/investments/" + position.get("id").asLong();
        assertThat(finance("GET", holdingPath, null, stranger).statusCode()).isEqualTo(404);
        assertThat(finance("PUT", holdingPath, holding, stranger).statusCode()).isEqualTo(404);
        assertThat(finance("DELETE", holdingPath, null, stranger).statusCode()).isEqualTo(404);

        var gift = new java.util.HashMap<>(holding);
        gift.put("name", "Gift");
        gift.put("type", "GOLD");
        gift.put("investedAmount", "0");
        gift.put("marketValue", "1250.25");
        var giftedHolding = finance("POST", "/investments", gift, owner);
        assertThat(giftedHolding.statusCode()).isEqualTo(201);
        assertThat(body(giftedHolding).get("returnPercentage").isNull()).isTrue();
        var portfolio = body(finance("GET", "/investments", null, owner));
        assertThat(portfolio.get("totals").get("marketValue").decimalValue()).isEqualByComparingTo("2500.50");
        assertThat(portfolio.get("allocation").get(0).get("percentage").decimalValue()).isEqualByComparingTo("50.00");
        assertThat(body(finance("GET", "/investments", null, stranger)).get("holdings").isEmpty()).isTrue();
        var revaluation = new java.util.HashMap<>(holding);
        revaluation.put("marketValue", "900.25");
        var loss = finance("PUT", holdingPath, revaluation, owner);
        assertThat(loss.statusCode()).isEqualTo(200);
        assertThat(body(loss).get("profitLoss").decimalValue()).isEqualByComparingTo("-100.00");
        assertThat(body(finance("GET", "/dashboard", null, owner)).get("portfolioValue").decimalValue())
                .isEqualByComparingTo("2150.50");
        assertThat(finance("DELETE", holdingPath, null, owner).statusCode()).isEqualTo(204);
        assertThat(finance("GET", holdingPath, null, owner).statusCode()).isEqualTo(404);

        var linked = new java.util.HashMap<>(holding);
        linked.put("type", "STOCKS");
        linked.put("quantity", "3");
        linked.put("instrumentKey", INSTRUMENT);
        linked.remove("marketValue");
        var lookup = "/investments/instruments?query=Reliance";
        assertThat(finance("GET", lookup, null, stranger).statusCode()).isEqualTo(503);
        var matches = body(finance("GET", lookup, null, owner));
        assertThat(matches.size()).isEqualTo(1);
        assertThat(matches.get(0).path("key").asText()).isEqualTo(INSTRUMENT);
        assertThat(finance("POST", "/investments", linked, stranger).statusCode()).isEqualTo(503);
        var live = finance("POST", "/investments", linked, owner);
        assertThat(live.statusCode()).isEqualTo(201);
        assertThat(body(live).get("marketValue").isNull()).isTrue();
        String livePath = "/investments/" + body(live).get("id").asLong();
        var firstQuote = awaitQuote(livePath, owner, "RECENT", "375.03");
        assertThat(firstQuote.get("unitPrice").decimalValue()).isEqualByComparingTo("125.01");
        quotePrice.set("130.25");
        awaitQuote(livePath, owner, "RECENT", "390.75");
        assertThat(body(finance("GET", "/dashboard", null, owner)).get("portfolioValue").decimalValue())
                .isEqualByComparingTo("1641.00");
        quotePrice.set(null);
        awaitQuote(livePath, owner, "LAST_KNOWN", "390.75");

        String updatedUsername = MARKET_USERNAME + "-new";
        var rename = finance("PATCH", "/profile/username", Map.of("username", updatedUsername), owner);
        assertThat(rename.statusCode()).isEqualTo(200);
        assertThat(body(rename).path("username").asText()).isEqualTo(updatedUsername);
        assertThat(body(rename).path("fullName").asText()).isEqualTo(marketAccount.get("fullName"));
        assertThat(finance("PATCH", "/profile/username", Map.of("username", MARKET_USERNAME), stranger).statusCode())
                .isEqualTo(409);
        assertThat(body(finance("GET", "/investments", null, owner)).path("marketEnabled").asBoolean()).isTrue();
        assertThat(send("POST", "/login", Map.of("identifier", MARKET_USERNAME,
                "password", marketAccount.get("password")), csrf, null).statusCode()).isEqualTo(401);
        assertThat(send("POST", "/login", Map.of("identifier", updatedUsername,
                "password", marketAccount.get("password")), csrf, null).statusCode()).isEqualTo(200);

        String newPhone = "+1555" + String.format(java.util.Locale.ROOT, "%09d",
                java.util.concurrent.ThreadLocalRandom.current().nextInt(1_000_000_000));
        assertThat(finance("POST", "/profile/phone-change", Map.of("phone", newPhone), owner)
                .statusCode()).isEqualTo(202);
        assertThat(body(finance("GET", "/auth/me", null, owner)).path("phone").asText())
                .isEqualTo(marketAccount.get("phone"));
        assertThat(finance("POST", "/profile/phone-change/verify", Map.of("otp", "823417"), stranger)
                .statusCode()).isEqualTo(400);
        assertThat(finance("POST", "/profile/phone-change/verify", Map.of("otp", "000000"), owner)
                .statusCode()).isEqualTo(400);
        var verified = finance("POST", "/profile/phone-change/verify", Map.of("otp", "823417"), owner);
        assertThat(verified.statusCode()).isEqualTo(200);
        assertThat(body(verified).path("phone").asText()).isEqualTo(newPhone);
        assertThat(body(finance("GET", "/auth/me", null, owner)).path("phone").asText()).isEqualTo(newPhone);
        assertThat(finance("POST", "/profile/phone-change/verify", Map.of("otp", "823417"), owner)
                .statusCode()).isEqualTo(400);
        verifyCsvImport(owner, stranger);
        var answer = finance("POST", "/assistant", Map.of("question", "What did I spend today?"), owner);
        assertThat(answer.statusCode()).isEqualTo(200);
        assertThat(body(answer).path("answer").asText()).contains("Education", "2,500.25");
        assertThat(body(finance("GET", "/assistant", null, owner)).size()).isOne();
        assertThat(body(finance("GET", "/assistant", null, stranger)).isEmpty()).isTrue();
        assertThat(finance("POST", "/assistant", Map.of("question", " "), owner).statusCode()).isEqualTo(400);
        var hedge = body(finance("POST", "/assistant", Map.of("question", "What is a hedge fund?"), owner));
        assertThat(hedge.path("answer").asText()).contains("hedge fund", "losses");
        var comparison = body(finance("POST", "/assistant",
                Map.of("question", "What should I prefer? Should I prefer SIP or gold purchase?"), owner));
        assertThat(comparison.path("answer").asText()).contains("SIP", "gold", "asset").doesNotContain("Net savings");
        var category = body(finance("POST", "/assistant",
                Map.of("question", "How much did I spend on education today?"), owner));
        assertThat(category.path("answer").asText()).contains("Education expenses", "2,500.25");
        var balance = body(finance("POST", "/assistant", Map.of("question", "How much cash is available today?"), owner));
        assertThat(balance.path("answer").asText()).contains("Available today", "Reserved for goals");
        var refused = finance("POST", "/assistant", Map.of("question", "Write a song"), owner);
        assertThat(body(refused).path("answer").asText()).contains("personal finance");
    }

    private void verifyCsvImport(String owner, String other) throws Exception {
        var transaction = Map.of("amount", "2500.25", "type", "INCOME", "category", "OTHER",
                "description", "CSV transfer", "transactionDate", "2020-12-01", "paymentMethod", "OTHER");
        var invalid = new java.util.HashMap<>(transaction);
        invalid.put("amount", "0.00");
        var badBatch = Map.of("rows", java.util.List.of(transaction, invalid));
        assertThat(finance("POST", "/transactions/import", badBatch, owner).statusCode()).isEqualTo(400);
        invalid.put("amount", "12.00");
        invalid.put("category", "NOT_A_CATEGORY");
        assertThat(finance("POST", "/transactions/import", badBatch, owner).statusCode()).isEqualTo(400);
        assertThat(body(finance("GET", "/transactions?query=CSV%20transfer", null, owner)).get("totalElements").asInt()).isZero();

        var batch = Map.of("rows", java.util.List.of(transaction));
        assertThat(body(finance("POST", "/transactions/import", batch, owner)).get("imported").asInt()).isOne();
        assertThat(finance("POST", "/transactions/import", batch, owner).statusCode()).isEqualTo(409);
        assertThat(body(finance("GET", "/transactions?query=CSV%20transfer", null, owner)).get("totalElements").asInt()).isOne();
        assertThat(body(finance("GET", "/transactions?query=CSV%20transfer", null, other)).get("totalElements").asInt()).isZero();

        var historicalExpense = new java.util.HashMap<>(transaction);
        historicalExpense.put("type", "EXPENSE");
        historicalExpense.put("description", "Historical CSV expense");
        var imported = finance("POST", "/transactions/import", Map.of("rows", java.util.List.of(historicalExpense)), owner);
        assertThat(imported.statusCode()).isEqualTo(200);
        var yearBeforeEdit = body(finance("GET", "/dashboard?period=YEAR", null, owner));
        assertThat(yearBeforeEdit.path("expenseCategories").findValuesAsText("category")).doesNotContain("Other");
        var entries = body(finance("GET", "/transactions?query=Historical%20CSV%20expense", null, owner));
        long id = entries.path("items").get(0).path("id").asLong();
        String today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).toString();
        historicalExpense.put("transactionDate", today);
        historicalExpense.put("category", "EDUCATION");
        assertThat(finance("PUT", "/transactions/" + id, historicalExpense, owner).statusCode()).isEqualTo(200);

        for (String period : java.util.List.of("DAY", "WEEK", "MONTH", "QUARTER", "YEAR")) {
            var updated = body(finance("GET", "/dashboard?period=" + period, null, owner));
            assertThat(updated.path("expenseCategories").findValuesAsText("category"))
                    .contains("Education").doesNotContain("Other");
        }
        var day = body(finance("GET", "/dashboard?period=DAY", null, owner));
        assertThat(day.path("start").asText()).isEqualTo(today);
        assertThat(day.path("end").asText()).isEqualTo(today);
        assertThat(day.path("cashFlow").size()).isOne();
        var otherDashboard = body(finance("GET", "/dashboard?period=DAY", null, other));
        assertThat(otherDashboard.path("expenseCategories").isEmpty()).isTrue();
    }

    private JsonNode awaitQuote(String path, String owner, String status, String marketValue) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(12).toNanos();
        JsonNode latest;
        do {
            latest = body(finance("GET", path, null, owner));
            if (status.equals(latest.path("quoteStatus").asText())
                    && latest.path("marketValue").isNumber()
                    && latest.path("marketValue").decimalValue().compareTo(new java.math.BigDecimal(marketValue)) == 0) {
                return latest;
            }
            Thread.sleep(250);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("Expected " + status + " holding value " + marketValue + ", received " + latest);
    }

    private HttpResponse<String> finance(String method, String path, Object data, String access) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api" + path))
                .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + access);
        if (data == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(data)));
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private Map<String, String> newAccount() {
        UUID id = UUID.randomUUID();
        String name = "test-" + id.toString().substring(0, 12);
        String phone = "+1555" + String.format(java.util.Locale.ROOT, "%09d",
                Math.floorMod(id.getLeastSignificantBits(), 1_000_000_000L));
        return Map.of("fullName", "Integration Test", "username", name, "email", name + "@example.com",
                "phone", phone, "password", "old-integration-password", "confirmPassword", "old-integration-password");
    }

    private HttpResponse<String> send(String method, String path, Object payload, JsonNode csrf, String access)
            throws Exception {
        var request = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10));
        if (csrf != null) {
            request.header(csrf.get("headerName").asText(), csrf.get("token").asText());
        }
        if (access != null) {
            request.header("Authorization", "Bearer " + access);
        }
        if (payload == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)));
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode body(HttpResponse<String> response) throws Exception {
        return json.readTree(response.body());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + "/api/auth" + path);
    }
}
