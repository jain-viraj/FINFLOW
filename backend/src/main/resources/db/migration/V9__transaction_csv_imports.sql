CREATE TABLE transaction_csv_imports (
    user_id BIGINT NOT NULL,
    batch_hash CHAR(64) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, batch_hash),
    CONSTRAINT fk_transaction_csv_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);
