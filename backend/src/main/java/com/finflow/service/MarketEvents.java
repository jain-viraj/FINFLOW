package com.finflow.service;

import com.finflow.exception.AuthException;
import java.io.IOException;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Service
public class MarketEvents {
    private static final int MAX_CLIENTS = 20;
    private final MarketQuotes quotes;
    private final ConcurrentHashMap<SseEmitter, Subscriber> clients = new ConcurrentHashMap<>();

    private record Subscriber(java.util.function.Supplier<Object> revisions, Object revision, Instant sentAt) {}

    public MarketEvents(MarketQuotes quotes) {
        this.quotes = quotes;
    }

    public synchronized SseEmitter subscribe(long owner, Instant tokenExpiry) throws IOException {
        if (!quotes.enabled(owner)) {
            throw new AuthException(HttpStatus.FORBIDDEN, "Market data is not connected for this account.");
        }
        if (clients.size() >= MAX_CLIENTS) {
            throw new AuthException(HttpStatus.TOO_MANY_REQUESTS, "Too many open market feeds.");
        }
        long expiresIn = tokenExpiry.toEpochMilli() - System.currentTimeMillis();
        if (expiresIn <= 0) throw new AuthException(HttpStatus.UNAUTHORIZED, "Session expired.");
        var emitter = new SseEmitter(Math.min(60_000, expiresIn));
        emitter.onCompletion(() -> clients.remove(emitter));
        emitter.onTimeout(() -> { clients.remove(emitter); emitter.complete(); });
        emitter.onError(error -> clients.remove(emitter));
        var revisions = quotes.revisions(owner);
        Object revision = revisions.get();
        emitter.send(SseEmitter.event().name("quotes").data("updated"));
        clients.put(emitter, new Subscriber(revisions, revision, Instant.now()));
        return emitter;
    }

    @Scheduled(fixedDelay = 250)
    public void publish() {
        Instant now = Instant.now();
        clients.forEach((client, previous) -> {
            Object revision = previous.revisions().get();
            if (previous.revision().equals(revision) && previous.sentAt().plusSeconds(15).isAfter(now)) return;
            try {
                client.send(SseEmitter.event().name("quotes").data("updated"));
                clients.replace(client, previous, new Subscriber(previous.revisions(), revision, now));
            } catch (IOException | IllegalStateException disconnected) {
                clients.remove(client);
                client.complete();
            }
        });
    }
}
