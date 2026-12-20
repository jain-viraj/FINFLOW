package com.finflow.service;

import com.finflow.exception.AuthException;
import com.finflow.repository.AuthStore;
import com.finflow.util.AuthSecrets;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthRateLimit {
    private final AuthStore store;
    private final AuthSecrets secrets;

    public AuthRateLimit(AuthStore store, AuthSecrets secrets) {
        this.store = store;
        this.secrets = secrets;
    }

    @Transactional(noRollbackFor = AuthException.class)
    public void check(String operation, String identifier, int maximum) {
        long minute = Instant.now().getEpochSecond() / 60 * 60;
        String key = secrets.digest("rate:" + operation, identifier);
        if (store.incrementBucket(key, minute) > maximum) {
            throw new AuthException(HttpStatus.TOO_MANY_REQUESTS, "Too many requests. Try again shortly.");
        }
    }

    @Scheduled(fixedDelay = 300_000)
    @Transactional
    public void cleanup() {
        store.purgeExpired(Instant.now());
    }
}
