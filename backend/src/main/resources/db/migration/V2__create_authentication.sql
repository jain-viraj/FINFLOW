CREATE TABLE refresh_tokens (
    token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    user_id BIGINT NOT NULL,
    family_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    rotated_at DATETIME(6),
    revoked_at DATETIME(6),
    CONSTRAINT fk_refresh_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    INDEX ix_refresh_family (user_id, family_id),
    INDEX ix_refresh_expiry (expires_at)
) ENGINE=InnoDB;

CREATE TABLE password_reset_otps (
    user_id BIGINT PRIMARY KEY,
    otp_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    grant_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin UNIQUE,
    expires_at DATETIME(6) NOT NULL,
    resend_at DATETIME(6) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_reset_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    INDEX ix_reset_expiry (expires_at)
) ENGINE=InnoDB;

CREATE TABLE auth_rate_limits (
    bucket_key CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    bucket_start BIGINT NOT NULL,
    hits INT UNSIGNED NOT NULL,
    PRIMARY KEY (bucket_key, bucket_start),
    INDEX ix_rate_limit_expiry (bucket_start)
) ENGINE=InnoDB;
