CREATE TABLE import_batches (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    batch_hash CHAR(64) NOT NULL,
    source_format VARCHAR(8) NOT NULL DEFAULT 'CSV',
    imported_count INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE TABLE statement_previews (
    id CHAR(36) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    file_hash CHAR(64) NOT NULL,
    source_format VARCHAR(8) NOT NULL,
    rows_json JSON NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    confirmed_at TIMESTAMP NULL,
    batch_id BIGINT NULL,
    FOREIGN KEY (batch_id) REFERENCES import_batches(id) ON DELETE SET NULL,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    INDEX ix_statement_preview_owner (user_id, created_at)
);

CREATE TABLE imported_transaction_keys (
    user_id BIGINT NOT NULL,
    row_hash CHAR(64) NOT NULL,
    transaction_id BIGINT NOT NULL,
    batch_id BIGINT NOT NULL,
    PRIMARY KEY (user_id, row_hash),
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    FOREIGN KEY (transaction_id) REFERENCES financial_transactions(id) ON DELETE CASCADE,
    FOREIGN KEY (batch_id) REFERENCES import_batches(id) ON DELETE CASCADE
);
