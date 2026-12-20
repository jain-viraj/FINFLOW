CREATE TABLE account_username_aliases (
    username VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    user_id BIGINT NOT NULL,
    CONSTRAINT fk_username_alias_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

INSERT INTO account_username_aliases (username, user_id)
SELECT username, id FROM users;

CREATE TABLE phone_change_otps (
    user_id BIGINT PRIMARY KEY,
    new_phone VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    otp_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    resend_at DATETIME(6) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    CONSTRAINT fk_phone_change_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    INDEX ix_phone_change_expiry (expires_at)
) ENGINE=InnoDB;
