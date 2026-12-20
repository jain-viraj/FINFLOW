CREATE TABLE investments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    type VARCHAR(24) NOT NULL CHECK (type IN
        ('STOCKS', 'MUTUAL_FUNDS', 'SIP', 'GOLD', 'FIXED_DEPOSIT', 'REAL_ESTATE', 'OTHER')),
    invested_amount DECIMAL(19,2) NOT NULL CHECK (invested_amount >= 0),
    market_value DECIMAL(19,2) NOT NULL CHECK (market_value >= 0),
    purchase_date DATE NOT NULL,
    quantity DECIMAL(19,6) NOT NULL CHECK (quantity > 0),
    notes VARCHAR(1000) NOT NULL DEFAULT '',
    valuation_at DATETIME(6) NOT NULL,
    valuation_source VARCHAR(24) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_investment_owner FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    INDEX ix_investment_owner (user_id, purchase_date DESC, id DESC)
) ENGINE=InnoDB;
