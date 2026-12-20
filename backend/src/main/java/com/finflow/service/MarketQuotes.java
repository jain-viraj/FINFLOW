package com.finflow.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.finflow.exception.AuthException;
import com.finflow.repository.InvestmentRepository;
import com.finflow.repository.UserRepository;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Service
public class MarketQuotes {
    public static final String KEY_PATTERN = "(NSE_EQ|BSE_EQ)[|]IN[A-Z0-9]{9}[0-9]";
    public static final int MAX_LINKED_HOLDINGS = 500;
    private static final Duration FRESHNESS = Duration.ofSeconds(60);

    public record Quote(BigDecimal price, Instant tradedAt, BigDecimal previousClose) {
        public Quote(BigDecimal price, Instant tradedAt) { this(price,tradedAt,null); }
    }
    public record Instrument(String key, String symbol, String name, String exchange) {}
    record Snapshot(Map<String, Quote> quotes, Set<String> refreshed, boolean streaming) {
        String status(String key, Quote quote) {
            if (quote == null) return "UNAVAILABLE";
            if (key.matches(DailyMarketData.KEY_PATTERN) || key.matches(FreeDailyMarket.KEY_PATTERN)) return "DAILY_CLOSE";
            return refreshed.contains(key) && quote.tradedAt().plus(FRESHNESS).isAfter(Instant.now())
                    ? (streaming ? "LIVE" : "RECENT") : "LAST_KNOWN";
        }
    }
    private static final Snapshot EMPTY = new Snapshot(Map.of(), Set.of(), false);

    private final InvestmentRepository investments;
    private final UserRepository users;
    private final String username;
    private final String accessToken;
    private final RestClient client;
    private final HttpClient http;
    private final ObjectMapper mapper;
    private final DailyMarketData daily;
    private final FreeDailyMarket free;
    private final com.fasterxml.jackson.databind.ObjectReader reader;
    private volatile Snapshot snapshot = EMPTY;
    private WebSocket socket;
    private Set<String> subscriptions = Set.of();
    private Instant retryAt = Instant.EPOCH;

    public MarketQuotes(InvestmentRepository investments, UserRepository users, ObjectMapper mapper, DailyMarketData daily,
            FreeDailyMarket free,
            @Value("${finflow.market.upstox-username}") String username,
            @Value("${finflow.market.upstox-access-token}") String accessToken,
            @Value("${finflow.market.upstox-base-url:https://api.upstox.com}") String baseUrl) {
        this.investments = investments;
        this.users = users;
        this.username = username.strip().toLowerCase(Locale.ROOT);
        this.accessToken = accessToken.strip();
        this.reader = mapper.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
        this.mapper = mapper;
        this.daily = daily;
        this.free = free;
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        var requests = new JdkClientHttpRequestFactory(http);
        requests.setReadTimeout(Duration.ofSeconds(3));
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(requests).build();
    }

    public boolean enabled(long owner) {
        return free.enabled() || upstoxEnabled(owner) || daily.enabled(owner);
    }

    static boolean supports(String key) {
        return key.matches(KEY_PATTERN) || key.matches(DailyMarketData.KEY_PATTERN) || key.matches(FreeDailyMarket.KEY_PATTERN);
    }

    static String source(String key) {
        if (key == null) return "MANUAL";
        if (key.matches(FreeDailyMarket.KEY_PATTERN)) return "TEJHQ";
        return key.matches(DailyMarketData.KEY_PATTERN) ? "TWELVE_DATA" : "UPSTOX";
    }

    boolean canLink(long owner, String key) {
        if (key.matches(FreeDailyMarket.KEY_PATTERN)) return free.enabled();
        return key.matches(DailyMarketData.KEY_PATTERN) ? daily.enabled(owner) : upstoxEnabled(owner);
    }

    private boolean upstoxEnabled(long owner) {
        return !username.isBlank() && !accessToken.isBlank()
                && users.findMarketOwner(username).filter(id -> id == owner).isPresent();
    }

    Snapshot snapshot(long owner) {
        Snapshot upstream = upstoxEnabled(owner) ? snapshot : EMPTY;
        boolean dailyEnabled = daily.enabled(owner);
        if (!dailyEnabled && !free.enabled()) return upstream;
        var combined = new HashMap<>(upstream.quotes());
        if (dailyEnabled) combined.putAll(daily.quotes());
        if (free.enabled()) combined.putAll(free.quotes());
        return new Snapshot(Map.copyOf(combined), upstream.refreshed(), upstream.streaming());
    }

    public java.util.function.Supplier<Object> revisions(long owner) {
        boolean upstox = upstoxEnabled(owner);
        boolean dailyEnabled = daily.enabled(owner);
        return () -> List.of(upstox ? snapshot : EMPTY, dailyEnabled ? daily.quotes() : Map.of(), free.revision());
    }

    public List<Instrument> search(long owner, String query) {
        String term = query.strip();
        if (term.length() < 2 || term.length() > 50) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "Enter between 2 and 50 characters.");
        }
        if (free.enabled()) return free.search(term);
        if (daily.enabled(owner)) return daily.search(term);
        if (!upstoxEnabled(owner)) {
            throw new AuthException(HttpStatus.SERVICE_UNAVAILABLE, "Market data is not connected for this account.");
        }
        try {
            JsonNode response = client.get().uri(builder -> builder.path("/v2/instruments/search")
                            .queryParam("query", "{query}").queryParam("exchanges", "NSE,BSE")
                            .queryParam("segments", "EQ").queryParam("records", 20).build(term))
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve().body(JsonNode.class);
            if (response != null && "success".equals(response.path("status").asText())
                    && response.path("data").isArray()) {
                var matches = new LinkedHashMap<String, Instrument>();
                for (var row : response.path("data")) {
                    String key = row.path("instrument_key").asText();
                    String symbol = row.path("trading_symbol").asText();
                    if (key.matches(KEY_PATTERN) && !symbol.isBlank()) {
                        matches.putIfAbsent(key, new Instrument(key, symbol, row.path("name").asText(symbol),
                                key.substring(0, 3)));
                    }
                }
                return List.copyOf(matches.values());
            }
        } catch (RestClientException failure) {
            // Provider response details can contain sensitive information.
        }
        throw new AuthException(HttpStatus.SERVICE_UNAVAILABLE, "Upstox search is unavailable. Check the market-data connection.");
    }

    @Scheduled(fixedDelay = 5000)
    public synchronized void refresh() {
        if (username.isBlank() || accessToken.isBlank()) return;
        Set<String> keys = new HashSet<>(users.findMarketOwner(username)
                .map(investments::findQuotedInstrumentKeys).orElseGet(List::of));
        keys.removeIf(key -> !key.matches(KEY_PATTERN));
        var retained = new HashMap<>(snapshot.quotes());
        retained.keySet().retainAll(keys);
        if (keys.isEmpty()) {
            disconnect();
            snapshot = EMPTY;
            return;
        }
        if (socket != null && !socket.isInputClosed() && !socket.isOutputClosed()) {
            if (!subscriptions.equals(keys)) {
                try {
                    var added = new HashSet<>(keys);
                    added.removeAll(subscriptions);
                    var removed = new HashSet<>(subscriptions);
                    removed.removeAll(keys);
                    sendSubscription("unsub", removed);
                    sendSubscription("sub", added);
                    subscriptions = Set.copyOf(keys);
                    var active = new HashSet<>(snapshot.refreshed());
                    active.retainAll(keys);
                    snapshot = new Snapshot(Map.copyOf(retained), Set.copyOf(active), true);
                } catch (Exception failure) {
                    disconnect();
                }
            }
            if (socket != null) return;
        }
        disconnect();
        if (!Instant.now().isBefore(retryAt)) {
            retryAt = Instant.now().plusSeconds(15);
            try {
                JsonNode response = client.get().uri("/v3/feed/market-data-feed/authorize")
                        .headers(headers -> headers.setBearerAuth(accessToken))
                        .retrieve().body(JsonNode.class);
                URI endpoint = URI.create(response.path("data").path("authorized_redirect_uri").asText());
                String host = endpoint.getHost();
                if (!"wss".equals(endpoint.getScheme()) || host == null || !host.endsWith(".upstox.com")
                        || endpoint.getUserInfo() != null) {
                    throw new IllegalArgumentException("Invalid Upstox feed endpoint");
                }
                socket = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(3))
                        .buildAsync(endpoint, new FeedListener()).get(4, TimeUnit.SECONDS);
                sendSubscription("sub", keys);
                subscriptions = Set.copyOf(keys);
                snapshot = new Snapshot(Map.copyOf(retained), Set.of(), true);
                return;
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                disconnect();
                return;
            } catch (Exception failure) {
                disconnect();
            }
        }
        try {
            String response = client.get().uri(builder -> builder.path("/v3/market-quote/quotes")
                            .queryParam("instrument_key", "{keys}").build(String.join(",", keys)))
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve().body(String.class);
            Map<String, Quote> current = parse(response == null ? null : reader.readTree(response), keys, Instant.now());
            for (var entry : current.entrySet()) {
                retained.merge(entry.getKey(), entry.getValue(), (prior, incoming) ->
                        incoming.tradedAt().isBefore(prior.tradedAt()) ? prior : incoming);
            }
            // A missing instrument retains its last valid price but loses recent-quote status.
            snapshot = new Snapshot(Map.copyOf(retained), Set.copyOf(current.keySet()), false);
        } catch (RestClientException | com.fasterxml.jackson.core.JsonProcessingException failure) {
            snapshot = new Snapshot(Map.copyOf(retained), Set.of(), false);
        }
    }

    private void sendSubscription(String method, Set<String> keys) throws Exception {
        if (keys.isEmpty()) return;
        byte[] request = mapper.writeValueAsBytes(Map.of("guid", UUID.randomUUID().toString(),
                "method", method, "data", Map.of("mode", "ltpc", "instrumentKeys", keys)));
        socket.sendBinary(ByteBuffer.wrap(request), true).get(2, TimeUnit.SECONDS);
    }

    @PreDestroy
    synchronized void disconnect() {
        if (socket != null) socket.abort();
        socket = null;
        subscriptions = Set.of();
    }

    private synchronized void receive(WebSocket source, Map<String, Quote> incoming) {
        if (source != socket || incoming.isEmpty()) return;
        var quotes = new HashMap<>(snapshot.quotes());
        var active = new HashSet<>(snapshot.refreshed());
        Instant latestAllowed = Instant.now().plusSeconds(10);
        incoming.forEach((key, quote) -> {
            if (!subscriptions.contains(key) || quote.tradedAt().isAfter(latestAllowed)) return;
            Quote prior = quotes.get(key);
            if (prior == null || !quote.tradedAt().isBefore(prior.tradedAt())) {
                quotes.put(key, quote);
                active.add(key);
            }
        });
        var updated = new Snapshot(Map.copyOf(quotes), Set.copyOf(active), true);
        if (!updated.equals(snapshot)) snapshot = updated;
    }

    private final class FeedListener implements WebSocket.Listener {
        private final ByteArrayOutputStream fragments = new ByteArrayOutputStream();

        @Override
        public CompletionStage<?> onBinary(WebSocket source, ByteBuffer data, boolean last) {
            if (fragments.size() + data.remaining() > 1024 * 1024) {
                source.abort();
                return null;
            }
            byte[] chunk = new byte[data.remaining()];
            data.get(chunk);
            fragments.writeBytes(chunk);
            if (last) {
                try {
                    receive(source, UpstoxFeedDecoder.decode(fragments.toByteArray()));
                } catch (IllegalArgumentException | ArithmeticException | IndexOutOfBoundsException
                        | java.nio.BufferUnderflowException malformed) {
                    source.abort();
                    return null;
                } finally {
                    fragments.reset();
                }
            }
            source.request(1);
            return null;
        }

        @Override
        public void onError(WebSocket source, Throwable failure) {
            source.abort();
        }
    }

    static Map<String, Quote> parse(JsonNode document, Set<String> requested, Instant now) {
        var quotes = new HashMap<String, Quote>();
        if (document == null || !"success".equals(document.path("status").asText())) return quotes;
        for (var row : document.path("data")) {
            String key = row.path("instrument_token").asText();
            JsonNode priceNode = row.path("last_price");
            if (!requested.contains(key) || !priceNode.isNumber()) continue;
            try {
                Instant tradedAt = Instant.ofEpochMilli(Long.parseLong(row.path("last_trade_time").asText()));
                BigDecimal price = priceNode.decimalValue();
                if (price.signum() > 0 && price.compareTo(new BigDecimal("100000000000000000")) < 0
                        && tradedAt.isAfter(Instant.EPOCH) && !tradedAt.isAfter(now.plusSeconds(10))) {
                    BigDecimal previous=decimal(row.path("prev_close_price"));
                    if(previous==null) {
                        BigDecimal change=decimal(row.path("net_change"));
                        if(change!=null) previous=price.subtract(change);
                    }
                    quotes.put(key, new Quote(price, tradedAt,validPreviousClose(previous)));
                }
            } catch (NumberFormatException invalid) {
                // An instrument without a valid last-trade timestamp is excluded.
            }
        }
        return quotes;
    }

    static BigDecimal decimal(JsonNode node) {
        if(node==null||node.isNull()||node.isMissingNode())return null;
        try { return node.isNumber()?node.decimalValue():new BigDecimal(node.asText()); }
        catch(NumberFormatException invalid){return null;}
    }

    static BigDecimal validPreviousClose(BigDecimal value) {
        return value!=null&&value.signum()>0&&value.compareTo(new BigDecimal("1e17"))<0?value:null;
    }
}
