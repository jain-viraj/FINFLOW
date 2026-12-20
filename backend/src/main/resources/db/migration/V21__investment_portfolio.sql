ALTER TABLE investments
    ADD COLUMN sector VARCHAR(80) NULL,
    ADD COLUMN symbol VARCHAR(50) NULL,
    ADD COLUMN deleted_at DATETIME(6) NULL,
    ADD INDEX ix_investment_active_owner (user_id, deleted_at, purchase_date DESC, id DESC),
    ADD INDEX ix_investment_deleted_at (deleted_at);
