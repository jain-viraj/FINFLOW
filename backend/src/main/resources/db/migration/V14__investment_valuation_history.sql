CREATE TABLE investment_valuation_history (
    investment_id BIGINT NOT NULL,
    observed_at DATETIME(6) NOT NULL,
    market_value DECIMAL(19,2) NOT NULL,
    invested_amount DECIMAL(19,2) NOT NULL,
    quantity DECIMAL(19,6) NOT NULL,
    valuation_source VARCHAR(24) NOT NULL,
    PRIMARY KEY (investment_id, observed_at, quantity, invested_amount),
    CONSTRAINT fk_valuation_investment FOREIGN KEY (investment_id) REFERENCES investments(id) ON DELETE CASCADE
) ENGINE=InnoDB;
