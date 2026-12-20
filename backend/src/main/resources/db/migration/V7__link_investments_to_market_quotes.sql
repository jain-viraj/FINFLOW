ALTER TABLE investments
    ADD COLUMN instrument_key VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin,
    MODIFY market_value DECIMAL(19,2) NULL,
    MODIFY valuation_at DATETIME(6) NULL;
