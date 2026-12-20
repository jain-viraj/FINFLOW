package com.finflow.repository;

import com.finflow.exception.AuthException;
import org.springframework.http.HttpStatus;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AuthStore {
    public record PhoneChange(String phone, String hash, Instant expiresAt, Instant resendAt, int attempts) {}

    public void reserveUsername(long owner, String username) {
        jdbc.sql("""
                INSERT INTO account_username_aliases (username, user_id) VALUES (?, ?)
                ON DUPLICATE KEY UPDATE username = account_username_aliases.username
                """).params(username, owner).update();
        long reservedBy = jdbc.sql("SELECT user_id FROM account_username_aliases WHERE username = ? FOR UPDATE")
                .param(username).query(Long.class).single();
        if (reservedBy != owner) throw new AuthException(HttpStatus.CONFLICT, "This username is unavailable.");
    }

    public Optional<PhoneChange> phoneChange(long owner) {
        return jdbc.sql("SELECT * FROM phone_change_otps WHERE user_id = ? FOR UPDATE").param(owner)
                .query((row, index) -> new PhoneChange(row.getString("new_phone"), row.getString("otp_hash"),
                        row.getTimestamp("expires_at").toInstant(), row.getTimestamp("resend_at").toInstant(),
                        row.getInt("attempts"))).optional();
    }

    public void savePhoneChange(long owner, String phone, String hash, Instant expires, Instant resend) {
        jdbc.sql("""
                INSERT INTO phone_change_otps (user_id, new_phone, otp_hash, expires_at, resend_at)
                VALUES (?, ?, ?, ?, ?) AS next_code
                ON DUPLICATE KEY UPDATE new_phone = next_code.new_phone, otp_hash = next_code.otp_hash,
                    expires_at = next_code.expires_at, resend_at = next_code.resend_at, attempts = 0
                """).params(owner, phone, hash, Timestamp.from(expires), Timestamp.from(resend)).update();
    }

    public void recordPhoneAttempt(long owner) {
        jdbc.sql("UPDATE phone_change_otps SET attempts = attempts + 1 WHERE user_id = ?").param(owner).update();
    }

    public void deletePhoneChange(long owner) {
        jdbc.sql("DELETE FROM phone_change_otps WHERE user_id = ?").param(owner).update();
    }
    private final JdbcClient jdbc;

    public AuthStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Refresh(long userId, String family, Instant expiresAt, boolean rotated, boolean revoked) {}
    public record Recovery(String otpHash, Instant expiresAt, Instant resendAt, int attempts) {}

    public void lockAccount(long userId) {
        jdbc.sql("SELECT id FROM users WHERE id = ? FOR UPDATE").param(userId).query(Long.class).single();
    }

    public Optional<Long> owner(String hash) {
        return jdbc.sql("SELECT user_id FROM refresh_tokens WHERE token_hash = ?")
                .param(hash).query(Long.class).optional();
    }

    public Optional<Refresh> refresh(String hash) {
        return jdbc.sql("SELECT * FROM refresh_tokens WHERE token_hash = ? FOR UPDATE").param(hash)
                .query((row, index) -> new Refresh(row.getLong("user_id"), row.getString("family_id"),
                        row.getTimestamp("expires_at").toInstant(), row.getTimestamp("rotated_at") != null,
                        row.getTimestamp("revoked_at") != null)).optional();
    }

    public void createRefresh(String hash, long userId, String family, Instant expiry) {
        jdbc.sql("INSERT INTO refresh_tokens(token_hash, user_id, family_id, expires_at) VALUES (?, ?, ?, ?)")
                .params(hash, userId, family, Timestamp.from(expiry)).update();
    }

    public void rotate(String hash, Instant now) {
        jdbc.sql("UPDATE refresh_tokens SET rotated_at = ? WHERE token_hash = ?")
                .params(Timestamp.from(now), hash).update();
    }

    public void revokeFamily(long userId, String family, Instant now) {
        jdbc.sql("UPDATE refresh_tokens SET revoked_at = ? WHERE user_id = ? AND family_id = ? AND revoked_at IS NULL")
                .params(Timestamp.from(now), userId, family).update();
    }

    public void revokeAll(long userId, Instant now) {
        jdbc.sql("UPDATE refresh_tokens SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL")
                .params(Timestamp.from(now), userId).update();
    }

    public boolean active(long userId, String family, Instant now) {
        return jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM refresh_tokens
                    WHERE user_id = ? AND family_id = ? AND expires_at > ?
                    AND rotated_at IS NULL AND revoked_at IS NULL)
                """).params(userId, family, Timestamp.from(now)).query(Boolean.class).single();
    }

    public Optional<Recovery> recovery(long userId) {
        return jdbc.sql("SELECT * FROM password_reset_otps WHERE user_id = ? FOR UPDATE").param(userId)
                .query((row, index) -> new Recovery(row.getString("otp_hash"),
                        row.getTimestamp("expires_at").toInstant(), row.getTimestamp("resend_at").toInstant(),
                        row.getInt("attempts"))).optional();
    }

    public void saveOtp(long userId, String hash, Instant expires, Instant resend) {
        jdbc.sql("""
                INSERT INTO password_reset_otps(user_id, otp_hash, expires_at, resend_at)
                VALUES (?, ?, ?, ?) AS fresh
                ON DUPLICATE KEY UPDATE otp_hash = fresh.otp_hash, expires_at = fresh.expires_at,
                    resend_at = fresh.resend_at, grant_hash = NULL, attempts = 0
                """).params(userId, hash, Timestamp.from(expires), Timestamp.from(resend)).update();
    }

    public void recordAttempt(long userId) {
        jdbc.sql("UPDATE password_reset_otps SET attempts = attempts + 1 WHERE user_id = ?")
                .param(userId).update();
    }

    public void saveGrant(long userId, String hash, Instant expires) {
        jdbc.sql("UPDATE password_reset_otps SET grant_hash = ?, otp_hash = NULL, expires_at = ? WHERE user_id = ?")
                .params(hash, Timestamp.from(expires), userId).update();
    }

    public Optional<Long> grantOwner(String hash, Instant now) {
        return jdbc.sql("SELECT user_id FROM password_reset_otps WHERE grant_hash = ? AND expires_at > ?")
                .params(hash, Timestamp.from(now)).query(Long.class).optional();
    }

    public boolean consumeGrant(long userId, String hash, Instant now) {
        return jdbc.sql("DELETE FROM password_reset_otps WHERE user_id = ? AND grant_hash = ? AND expires_at > ?")
                .params(userId, hash, Timestamp.from(now)).update() == 1;
    }

    public int incrementBucket(String key, long bucket) {
        jdbc.sql("""
                INSERT INTO auth_rate_limits(bucket_key, bucket_start, hits) VALUES (?, ?, 1)
                ON DUPLICATE KEY UPDATE hits = hits + 1
                """).params(key, bucket).update();
        return jdbc.sql("SELECT hits FROM auth_rate_limits WHERE bucket_key = ? AND bucket_start = ?")
                .params(key, bucket).query(Integer.class).single();
    }

    public void purgeExpired(Instant now) {
        jdbc.sql("DELETE FROM refresh_tokens WHERE expires_at <= ? LIMIT 1000")
                .param(Timestamp.from(now)).update();
        jdbc.sql("DELETE FROM password_reset_otps WHERE expires_at <= ? LIMIT 1000")
                .param(Timestamp.from(now)).update();
        jdbc.sql("DELETE FROM phone_change_otps WHERE expires_at <= ? LIMIT 1000")
                .param(Timestamp.from(now)).update();
        jdbc.sql("DELETE FROM auth_rate_limits WHERE bucket_start < ? LIMIT 1000")
                .param(now.minusSeconds(3600).getEpochSecond()).update();
    }
}
