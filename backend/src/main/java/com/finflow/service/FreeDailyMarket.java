package com.finflow.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.exception.AuthException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Service
class FreeDailyMarket {
    static final String KEY_PATTERN = "(NSE|BSE)[|][A-Z0-9][A-Z0-9.&_/-]{0,18}";
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    record Listing(MarketQuotes.Instrument instrument, MarketQuotes.Quote quote) {}
    record Exchange(LocalDate date, Map<String, Listing> listings) {}

    private final boolean enabled;
    private final RestClient client;
    private final ObjectMapper cacheMapper = new ObjectMapper();
    private final Path cacheDirectory = Files.isDirectory(Path.of("work")) ? Path.of("work", "market-cache") : Path.of("../work", "market-cache");
    private volatile java.time.Instant lastRefreshAttempt = java.time.Instant.EPOCH;
    private volatile Map<String, Exchange> exchanges = Map.of();
    private final Map<String, HistoryEntry> historyCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, java.time.Instant> historyRetry = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.ArrayDeque<java.time.Instant> historyRequests = new java.util.ArrayDeque<>();

    record PricePeriod(LocalDate openingDate, BigDecimal openingPrice, LocalDate closingDate, BigDecimal closingPrice) {}
    private record HistoryEntry(JsonNode document, java.time.Instant fetchedAt) {}

    FreeDailyMarket(@Value("${finflow.market.free-daily-enabled:false}") boolean enabled,
            @Value("${server.address:}") String bindAddress,
            @Value("${finflow.market.free-daily-base-url:https://api.tejhq.dev}") String baseUrl) {
        if (enabled && !"127.0.0.1".equals(bindAddress)) {
            throw new IllegalArgumentException("Free daily pricing requires SERVER_ADDRESS=127.0.0.1");
        }
        this.enabled = enabled;
        var requests = new JdkClientHttpRequestFactory(java.net.http.HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3)).build());
        requests.setReadTimeout(Duration.ofSeconds(15));
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(requests).build();
        if (enabled) loadCache();
    }

    boolean enabled() { return enabled; }

    PricePeriod pricePeriod(String key, LocalDate start, LocalDate end) {
        if (!enabled || key == null || !key.matches(KEY_PATTERN)) return null;
        HistoryEntry entry = history(key, end);
        return entry == null ? null : parsePeriod(entry.document(), start, end);
    }

    private synchronized HistoryEntry history(String key, LocalDate end) {
        var now = java.time.Instant.now();
        HistoryEntry cached = historyCache.get(key);
        if (cached == null) {
            cached = loadHistory(key);
            if (cached != null) historyCache.put(key, cached);
        }
        if (cached != null && cached.fetchedAt().plusSeconds(1800).isAfter(now)
                && !LocalDate.parse(cached.document().path("meta").path("to").asText()).isBefore(end)) {
            return cached;
        }
        if (historyRetry.getOrDefault(key, java.time.Instant.EPOCH).isAfter(now)) return cached;
        while (!historyRequests.isEmpty() && historyRequests.peekFirst().isBefore(now.minusSeconds(10))) {
            historyRequests.removeFirst();
        }
        if (historyRequests.size() >= 4) return cached;
        historyRequests.addLast(now);
        historyRetry.put(key, now.plusSeconds(300));
        try {
            String[] instrument = key.split("[|]", 2);
            // One year of history covers every reporting period and its preceding market close.
            LocalDate from = end.minusDays(376);
            JsonNode response = client.get().uri("/v1/ohlcv/{exchange}/{symbol}?from={from}&to={to}",
                    instrument[0].toLowerCase(Locale.ROOT), instrument[1], from, end)
                    .retrieve().body(JsonNode.class);
            if (!validHistory(response, key)) return cached;
            HistoryEntry fresh = new HistoryEntry(response, now);
            historyCache.put(key, fresh);
            saveHistory(key, response);
            return fresh;
        } catch (RestClientException unavailable) {
            return cached;
        }
    }

    private Path historyFile(String key) {
        // The validated key may contain a slash. Encode it so it cannot create a path.
        return cacheDirectory.resolve("history-" + key.replace("|", "-").replace("/", "%2F") + ".json");
    }

    private HistoryEntry loadHistory(String key) {
        try {
            Path file = historyFile(key);
            if (!Files.isRegularFile(file) || Files.size(file) > 2 * 1024 * 1024) return null;
            JsonNode document = cacheMapper.readTree(Files.readAllBytes(file));
            return validHistory(document, key)
                    ? new HistoryEntry(document, Files.getLastModifiedTime(file).toInstant()) : null;
        } catch (Exception invalid) {
            return null;
        }
    }

    private void saveHistory(String key, JsonNode document) {
        try {
            Files.createDirectories(cacheDirectory);
            Path file = historyFile(key);
            Path temporary = Files.createTempFile(cacheDirectory, "history-", ".tmp");
            try {
                Files.write(temporary, cacheMapper.writeValueAsBytes(document));
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (java.io.IOException unavailable) {
            // Verified prices remain available in memory.
        }
    }

    static boolean validHistory(JsonNode document, String key) {
        if (document == null || !document.path("data").isArray() || document.path("data").isEmpty()) return false;
        var meta = document.path("meta");
        String[] instrument = key.split("[|]", 2);
        if (!instrument[0].equalsIgnoreCase(meta.path("exchange").asText())
                || !instrument[1].equalsIgnoreCase(meta.path("symbol").asText())) return false;
        try {
            LocalDate from = LocalDate.parse(meta.path("from").asText());
            LocalDate to = LocalDate.parse(meta.path("to").asText());
            return !from.isAfter(to) && !to.isAfter(LocalDate.now(INDIA));
        } catch (java.time.format.DateTimeParseException invalid) {
            return false;
        }
    }
    static PricePeriod parsePeriod(JsonNode response, LocalDate start, LocalDate end) {
        if (response == null || !response.path("data").isArray()) return null;
        LocalDate openingDate = null, closingDate = null;
        BigDecimal opening = null, closing = null;
        for (var row : response.path("data")) {
            try {
                LocalDate date = LocalDate.parse(row.path("date").asText());
                if (!row.path("close").isNumber() || date.isAfter(end)) continue;
                BigDecimal price = row.path("close").decimalValue();
                if (price.signum() <= 0 || price.compareTo(new BigDecimal("1e17")) >= 0) continue;
                if (date.isBefore(start) && !date.isBefore(start.minusDays(10))
                        && (openingDate == null || date.isAfter(openingDate))) {
                    openingDate = date;
                    opening = price;
                } else if (!date.isBefore(start) && !date.isBefore(end.minusDays(10))
                        && (closingDate == null || date.isAfter(closingDate))) {
                    closingDate = date;
                    closing = price;
                }
            } catch (java.time.format.DateTimeParseException ignored) { }
        }
        return opening == null || closing == null ? null : new PricePeriod(openingDate, opening, closingDate, closing);
    }

    Object revision() { return exchanges; }

    Map<String, MarketQuotes.Quote> quotes() {
        var result = new HashMap<String, MarketQuotes.Quote>();
        exchanges.values().forEach(exchange -> exchange.listings().forEach((key, listing) -> result.put(key, listing.quote())));
        return result;
    }

    List<MarketQuotes.Instrument> search(String term) {
        if (exchanges.isEmpty() && lastRefreshAttempt.plusSeconds(15).isBefore(java.time.Instant.now())) refresh();
        if (exchanges.isEmpty()) {
            throw new AuthException(HttpStatus.SERVICE_UNAVAILABLE, "Daily prices are loading or the provider is unavailable. Try again shortly.");
        }
        String query = term.toUpperCase(Locale.ROOT);
        return exchanges.values().stream().flatMap(exchange -> exchange.listings().values().stream())
                .map(Listing::instrument)
                .filter(item -> item.symbol().contains(query) || item.name().toUpperCase(Locale.ROOT).contains(query))
                .sorted(Comparator.comparing((MarketQuotes.Instrument item) -> !item.symbol().equals(query))
                        .thenComparing(MarketQuotes.Instrument::symbol).thenComparing(MarketQuotes.Instrument::exchange))
                .limit(20).toList();
    }

    @Scheduled(initialDelay = 1000, fixedDelay = 300_000)
    synchronized void refresh() {
        if (!enabled) return;
        if (lastRefreshAttempt.plusSeconds(10).isAfter(java.time.Instant.now())) return;
        lastRefreshAttempt = java.time.Instant.now();
        try {
            JsonNode status = client.get().uri("/v1/status").retrieve().body(JsonNode.class);
            if (status == null) return;
            LocalDate tradingDate = LocalDate.parse(status.path("trading_date").asText());
            if (tradingDate.isAfter(LocalDate.now(INDIA))) return;
            for (String venue : List.of("NSE", "BSE")) {
                Exchange prior = exchanges.get(venue);
                if (prior != null && !tradingDate.isAfter(prior.date())) continue;
                try {
                    JsonNode rows = client.get().uri("/v1/snapshot/{exchange}?date={date}",
                            venue.toLowerCase(Locale.ROOT), tradingDate).retrieve().body(JsonNode.class);
                    Map<String, Listing> listings = parse(rows, venue, tradingDate);
                    if (!listings.isEmpty()) {
                        var updated = new HashMap<>(exchanges);
                        if (prior != null) updated.put(venue, new Exchange(tradingDate, merge(prior.listings(), listings)));
                        else updated.put(venue, new Exchange(tradingDate, listings));
                        exchanges = Map.copyOf(updated);
                        saveCache(venue, tradingDate, rows);
                    }
                } catch (RestClientException unavailable) {
                    // Preserve verified data while the exchange snapshot is unavailable.
                }
            }
        } catch (RestClientException | java.time.format.DateTimeParseException unavailable) {
            // Retry on the next scheduled check.
        }
    }

    private void loadCache() {
        var loaded = new HashMap<String, Exchange>();
        for (String venue : List.of("NSE", "BSE")) {
            try {
                Path file = cacheDirectory.resolve(venue + ".json");
                if (!Files.isRegularFile(file) || Files.size(file) > 4 * 1024 * 1024) continue;
                var stored = cacheMapper.readTree(Files.readAllBytes(file));
                LocalDate date = LocalDate.parse(stored.path("date").asText());
                if (date.isAfter(LocalDate.now(INDIA))) continue;
                var listings = parse(stored.path("snapshot"), venue, date);
                if (!listings.isEmpty()) loaded.put(venue, new Exchange(date, listings));
            } catch (Exception invalid) {
                // Unavailable or invalid cached data is ignored.
            }
        }
        exchanges = Map.copyOf(loaded);
    }

    private void saveCache(String venue, LocalDate date, JsonNode rows) {
        try {
            Files.createDirectories(cacheDirectory);
            var document = cacheMapper.createObjectNode();
            document.put("date", date.toString());
            document.set("snapshot", rows);
            Path temporary = cacheDirectory.resolve(venue + ".tmp");
            Files.write(temporary, cacheMapper.writeValueAsBytes(document));
            Files.move(temporary, cacheDirectory.resolve(venue + ".json"), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception unavailable) {
            // The in-memory verified price data remains usable.
        }
    }

    private static Map<String, Listing> merge(Map<String, Listing> old, Map<String, Listing> fresh) {
        var result = new HashMap<>(old);
        result.putAll(fresh);
        return Map.copyOf(result);
    }

    static Map<String, Listing> parse(JsonNode response, String venue, LocalDate tradingDate) {
        var listings = new HashMap<String, Listing>();
        if (response == null || !response.path("data").isArray()) return Map.of();
        for (var row : response.path("data")) {
            String symbol = row.path("symbol").asText().toUpperCase(Locale.ROOT);
            String key = venue + "|" + symbol;
            JsonNode close = row.path("close");
            if (!key.matches(KEY_PATTERN) || !close.isNumber()) continue;
            BigDecimal value = close.decimalValue();
            if (value.signum() <= 0 || value.compareTo(new BigDecimal("1e17")) >= 0) continue;
            var quote = new MarketQuotes.Quote(value, tradingDate.atTime(LocalTime.of(15, 30)).atZone(INDIA).toInstant(),
                    MarketQuotes.validPreviousClose(MarketQuotes.decimal(row.path("prev_close"))));
            listings.putIfAbsent(key, new Listing(new MarketQuotes.Instrument(key, symbol,
                    row.path("name").asText(symbol), venue), quote));
        }
        return Map.copyOf(listings);
    }
}
