package com.finflow.service;

import com.finflow.dto.AuthDtos;
import com.finflow.entity.User;
import com.finflow.exception.AuthException;
import com.finflow.repository.AuthStore;
import com.finflow.repository.UserRepository;
import com.finflow.security.JwtConfiguration;
import com.finflow.util.AuthSecrets;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class AuthService {
    private static final Duration ACCESS_LIFETIME = Duration.ofMinutes(10);
    private static final Duration SESSION_LIFETIME = Duration.ofDays(30);
    private static final String TOKEN_PATTERN = "[A-Za-z0-9_-]{43}";
    private final UserRepository users;
    private final AuthStore store;
    private final PasswordEncoder passwords;
    private final AuthSecrets secrets;
    private final JwtEncoder jwt;
    private final OtpDelivery delivery;
    private final String dummyHash;

    public AuthService(UserRepository users, AuthStore store, PasswordEncoder passwords,
            AuthSecrets secrets, JwtEncoder jwt, OtpDelivery delivery) {
        this.users = users;
        this.store = store;
        this.passwords = passwords;
        this.secrets = secrets;
        this.jwt = jwt;
        this.delivery = delivery;
        this.dummyHash = passwords.encode(secrets.token());
    }

    public record Issued(AuthDtos.Session session, String refresh, Duration refreshLifetime) {}

    @Transactional
    public Issued register(AuthDtos.Registration form) {
        confirmPassword(form.password(), form.confirmPassword());
        var user = users.saveAndFlush(new User(form.fullName().strip(), canonical(form.username()),
                canonical(form.email()), form.phone(), passwords.encode(form.password())));
        store.reserveUsername(user.getId(), user.getUsername());
        return beginSession(user);
    }

    @Transactional
    public Issued login(AuthDtos.Login form) {
        if (form.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw unauthorized();
        }
        String identifier = canonical(form.identifier());
        var user = users.lockByIdentifier(identifier);
        String hash = user.map(User::getPasswordHash).orElse(dummyHash);
        if (!passwords.matches(form.password(), hash) || user.isEmpty()) {
            throw unauthorized();
        }
        return beginSession(user.orElseThrow());
    }

    @Transactional(noRollbackFor = AuthException.class)
    public Issued refresh(String rawToken) {
        String hash = refreshHash(rawToken);
        long owner = store.owner(hash).orElseThrow(AuthService::unauthorized);
        store.lockAccount(owner);
        var old = store.refresh(hash).orElseThrow(AuthService::unauthorized);
        Instant now = Instant.now();
        if (old.revoked() || !old.expiresAt().isAfter(now)) {
            throw unauthorized();
        }
        if (old.rotated()) {
            store.revokeFamily(owner, old.family(), now);
            throw unauthorized();
        }
        store.rotate(hash, now);
        return issue(users.findById(owner).orElseThrow(), old.family(), now, old.expiresAt());
    }

    @Transactional
    public void logout(String rawToken) {
        if (rawToken == null || !rawToken.matches(TOKEN_PATTERN)) {
            return;
        }
        String hash = refreshHash(rawToken);
        store.owner(hash).ifPresent(owner -> {
            store.lockAccount(owner);
            store.refresh(hash).ifPresent(row -> store.revokeFamily(owner, row.family(), Instant.now()));
        });
    }

    @Transactional(readOnly = true)
    public AuthDtos.Account account(long id) {
        return users.findById(id).map(AuthDtos.Account::from).orElseThrow(AuthService::unauthorized);
    }

    @Transactional
    public void requestOtp(AuthDtos.Recovery form) {
        delivery.checkAvailable();
        users.lockByEmail(canonical(form.email()))
                .ifPresent(user -> {
                    Instant now = Instant.now();
                    if (store.recovery(user.getId()).filter(row -> row.resendAt().isAfter(now)).isPresent()) {
                        return;
                    }
                    String code = delivery.createCode();
                    store.saveOtp(user.getId(), otpHash(user.getId(), code),
                            now.plusSeconds(300), now.plusSeconds(60));
                    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            delivery.deliver(user.getEmail(), code);
                        }
                    });
                });
    }

    @Transactional(noRollbackFor = AuthException.class)
    public AuthDtos.ResetGrant verifyOtp(AuthDtos.Verification form) {
        User user = users.lockByEmail(canonical(form.email()))
                .orElseThrow(AuthService::invalidRecovery);
        long owner = user.getId();
        Instant now = Instant.now();
        var otp = store.recovery(owner)
                .filter(row -> row.otpHash() != null && row.expiresAt().isAfter(now) && row.attempts() < 5)
                .orElseThrow(AuthService::invalidRecovery);
        if (!secrets.matches(otp.otpHash(), otpHash(owner, form.otp()))) {
            store.recordAttempt(owner);
            throw invalidRecovery();
        }
        String grant = secrets.token();
        store.saveGrant(owner, secrets.digest("email-reset", grant), now.plusSeconds(300));
        return new AuthDtos.ResetGrant(grant);
    }

    @Transactional
    public void reset(AuthDtos.Reset form) {
        confirmPassword(form.password(), form.confirmPassword());
        String hash = secrets.digest("email-reset", form.resetToken());
        long owner = store.grantOwner(hash, Instant.now()).orElseThrow(AuthService::invalidRecovery);
        store.lockAccount(owner);
        Instant now = Instant.now();
        if (!store.consumeGrant(owner, hash, now)) {
            throw invalidRecovery();
        }
        users.findById(owner).orElseThrow().replacePasswordHash(passwords.encode(form.password()));
        store.revokeAll(owner, now);
        store.deletePhoneChange(owner);
    }

    private Issued beginSession(User user) {
        Instant now = Instant.now();
        return issue(user, UUID.randomUUID().toString(), now, now.plus(SESSION_LIFETIME));
    }

    private Issued issue(User user, String family, Instant now, Instant sessionExpiry) {
        String raw = secrets.token();
        store.createRefresh(refreshHash(raw), user.getId(), family, sessionExpiry);
        Instant expiry = now.plus(ACCESS_LIFETIME);
        if (expiry.isAfter(sessionExpiry)) {
            expiry = sessionExpiry;
        }
        var claims = JwtClaimsSet.builder().issuer(JwtConfiguration.ISSUER)
                .audience(List.of(JwtConfiguration.ISSUER)).subject(user.getId().toString())
                .issuedAt(now).expiresAt(expiry).id(UUID.randomUUID().toString())
                .claim("sid", family).claim("role", user.getRole().name()).claim("scope", "finflow").build();
        String access = jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new Issued(new AuthDtos.Session(access, Duration.between(now, expiry).toSeconds(),
                AuthDtos.Account.from(user)), raw, Duration.between(now, sessionExpiry));
    }

    private String refreshHash(String raw) {
        if (raw == null || !raw.matches(TOKEN_PATTERN)) {
            throw unauthorized();
        }
        return secrets.digest("refresh", raw);
    }

    private String otpHash(long userId, String code) {
        return secrets.digest("email-otp:" + userId, code);
    }

    private static void confirmPassword(String password, String confirmation) {
        if (!password.equals(confirmation) || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "Passwords must match and fit within 72 UTF-8 bytes.");
        }
    }

    private static String canonical(String value) {
        return value.strip().toLowerCase(Locale.ROOT);
    }

    private static AuthException unauthorized() {
        return new AuthException(HttpStatus.UNAUTHORIZED, "Invalid credentials or expired session.");
    }

    private static AuthException invalidRecovery() {
        return new AuthException(HttpStatus.BAD_REQUEST, "Invalid or expired recovery credentials.");
    }
}
