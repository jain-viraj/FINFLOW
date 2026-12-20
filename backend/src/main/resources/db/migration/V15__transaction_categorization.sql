INSERT INTO categories(code,name) VALUES
    ('GROCERIES','Groceries'), ('SUBSCRIPTIONS','Subscriptions'), ('FINANCE','Finance'),
    ('AUTOPAY','Auto-pay'), ('REFUND','Refund'), ('INTEREST','Interest'),
    ('OTHER_INCOME','Other Income'), ('TRANSFER','Transfer');

CREATE TABLE category_rules (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NULL,
    match_type VARCHAR(24) NOT NULL,
    pattern VARCHAR(180) NOT NULL,
    category_code VARCHAR(30) NOT NULL,
    direction VARCHAR(8) NOT NULL,
    priority INT NOT NULL DEFAULT 0,
    source VARCHAR(12) NOT NULL,
    confidence DECIMAL(3,2) NOT NULL DEFAULT 1.00,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_rule_owner FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_rule_category FOREIGN KEY (category_code) REFERENCES categories(code),
    CONSTRAINT chk_rule_type CHECK (match_type IN ('TOKEN','EXACT_MERCHANT','REGEX')),
    CONSTRAINT chk_rule_direction CHECK (direction IN ('DEBIT','CREDIT','ANY')),
    CONSTRAINT chk_rule_source CHECK (source IN ('SYSTEM','USER','LLM')),
    UNIQUE KEY uq_owner_merchant_rule (user_id, match_type, pattern, direction, source),
    INDEX ix_category_rule_lookup (user_id, source, priority)
) ENGINE=InnoDB;

ALTER TABLE financial_transactions
    ADD COLUMN raw_description VARCHAR(200) NULL,
    ADD COLUMN normalized_merchant VARCHAR(180) NULL,
    ADD COLUMN classification VARCHAR(16) NOT NULL DEFAULT 'NORMAL',
    ADD COLUMN category_source VARCHAR(16) NOT NULL DEFAULT 'MANUAL',
    ADD COLUMN category_confidence DECIMAL(3,2) NOT NULL DEFAULT 1.00,
    ADD COLUMN matched_rule BIGINT NULL,
    ADD COLUMN needs_review BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT chk_transaction_classification CHECK (classification IN ('NORMAL','REFUND','TRANSFER')),
    ADD CONSTRAINT fk_transaction_rule FOREIGN KEY (matched_rule) REFERENCES category_rules(id) ON DELETE SET NULL,
    ADD INDEX ix_transaction_merchant (user_id, normalized_merchant, needs_review);

UPDATE financial_transactions SET raw_description=description;
