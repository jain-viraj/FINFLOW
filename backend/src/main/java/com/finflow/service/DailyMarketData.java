package com.finflow.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.finflow.exception.AuthException;
import com.finflow.repository.InvestmentRepository;
import com.finflow.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Service
class DailyMarketData {
    static final String KEY_PATTERN = "(XNSE|XBOM)[|][A-Z0-9][A-Z0-9.&_/-]{0,18}";
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final LocalTime CLOSE = LocalTime.of(15, 30);
    private final UserRepository users;
    private final InvestmentRepository investments;
    private final RestClient client;
    private final String username;
    private final String apiKey;
    private final Map<String, Instant> nextCheck = new HashMap<>();
    private volatile Map<String, MarketQuotes.Quote> quotes = Map.of();

    DailyMarketData(UserRepository users, InvestmentRepository investments,
            @Value("${finflow.market.twelve-data-username}") String username,
            @Value("${finflow.market.twelve-data-api-key}") String apiKey,
            @Value("${finflow.market.twelve-data-base-url:https://api.twelvedata.com}") String baseUrl) {
        this.users = users;
        this.investments = investments;
        this.username = username.strip().toLowerCase(Locale.ROOT);
        this.apiKey = apiKey.strip();
        var http = java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        var requests = new JdkClientHttpRequestFactory(http);
        requests.setReadTimeout(Duration.ofSeconds(3));
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(requests)
                .defaultHeader("Authorization", "apikey " + this.apiKey).build();
    }

    boolean enabled(long owner) {
        return configured() && users.findMarketOwner(username).filter(id -> id == owner).isPresent();
    }

    Map<String, MarketQuotes.Quote> quotes() {
        return quotes;
    }

    private boolean configured() {
        return !username.isBlank() && !apiKey.isBlank();
    }

    List<MarketQuotes.Instrument> search(String term) {
        try {
            JsonNode response = client.get().uri(builder -> builder.path("/symbol_search")
                            .queryParam("symbol", "{symbol}").queryParam("outputsize", 50).build(term))
                    .retrieve().body(JsonNode.class);
            if (response != null && response.path("data").isArray()) return instruments(response);
        } catch (RestClientException failure) {
            // Keep provider diagnostics and credentials off the response.
        }
        throw new AuthException(HttpStatus.SERVICE_UNAVAILABLE, "Daily stock search is unavailable. Check the Twelve Data connection.");
    }

    static List<MarketQuotes.Instrument> instruments(JsonNode response) {
        var matches = new LinkedHashMap<String, MarketQuotes.Instrument>();
        for (var row : response.path("data")) {
            String mic = row.path("mic_code").asText();
            String symbol = row.path("symbol").asText().toUpperCase(Locale.ROOT);
            String key = mic + "|" + symbol;
            if (key.matches(KEY_PATTERN) && "INR".equals(row.path("currency").asText())) {
                matches.putIfAbsent(key, new MarketQuotes.Instrument(key, symbol,
                        row.path("instrument_name").asText(symbol), mic.equals("XNSE") ? "NSE" : "BSE"));
            }
        }
        return matches.values().stream().limit(20).toList();
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 5000)
    void refresh() {
        if (!configured()) return;
        var keys = users.findMarketOwner(username).stream().flatMap(id -> investments.findQuotedInstrumentKeys(id).stream())
                .filter(key -> key.matches(KEY_PATTERN)).toList();
        nextCheck.keySet().retainAll(keys);
        var updated = new HashMap<>(quotes);
        updated.keySet().retainAll(Set.copyOf(keys));
        var now = Instant.now();
        var india = now.atZone(INDIA);
        LocalDate latest = india.toLocalDate().minusDays(india.toLocalTime().isBefore(CLOSE) ? 1 : 0);
        keys.stream().filter(key -> !nextCheck.getOrDefault(key, Instant.EPOCH).isAfter(now))
                .filter(key -> !updated.containsKey(key)
                        || updated.get(key).tradedAt().atZone(INDIA).toLocalDate().isBefore(latest))
                .sorted(java.util.Comparator.comparing(key -> nextCheck.getOrDefault(key, Instant.EPOCH)))
                .limit(4).forEach(key -> {
                    nextCheck.put(key, now.plus(Duration.ofMinutes(15)));
                    String[] listing = key.split("[|]", 2);
                    try {
                        JsonNode response = client.get().uri(builder -> builder.path("/time_series")
                                        .queryParam("symbol", "{symbol}").queryParam("mic_code", listing[0])
                                        .queryParam("interval", "1day").queryParam("outputsize", 1).queryParam("previous_close", true)
                                        .queryParam("end_date", latest.toString()).queryParam("adjust", "none")
                                        .build(listing[1]))
                                .retrieve().body(JsonNode.class);
                        var price = closingQuote(response, listing[0], listing[1], latest);
                        if (price != null) {
                            updated.merge(key, price, (previous, incoming) ->
                                    incoming.tradedAt().isBefore(previous.tradedAt()) ? previous : incoming);
                        }
                    } catch (RestClientException failure) {
                        // Retain the last verified close during upstream outages.
                    }
                });
        if (!updated.equals(quotes)) quotes = Map.copyOf(updated);
    }

    static MarketQuotes.Quote closingQuote(JsonNode response, String mic, String symbol, LocalDate latest) {
        if (response == null || !"ok".equals(response.path("status").asText())) return null;
        var meta = response.path("meta");
        if (!mic.equals(meta.path("mic_code").asText()) || !symbol.equalsIgnoreCase(meta.path("symbol").asText())
                || !"INR".equals(meta.path("currency").asText())) return null;
        var row = response.path("values").path(0);
        try {
            var close = new BigDecimal(row.path("close").asText());
            var date = LocalDate.parse(row.path("datetime").asText());
            if (date.isAfter(latest) || close.signum() <= 0 || close.compareTo(new BigDecimal("1e17")) >= 0) return null;
            return new MarketQuotes.Quote(close, date.atTime(CLOSE).atZone(INDIA).toInstant(),
                    MarketQuotes.validPreviousClose(MarketQuotes.decimal(row.path("previous_close"))));
        } catch (NumberFormatException | java.time.format.DateTimeParseException invalid) {
            return null;
        }
    }
}
