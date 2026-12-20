INSERT INTO categories(code,name) VALUES ('LOAN_EMI','Loan EMI');

CREATE TABLE loans (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    recurring_id BIGINT NOT NULL UNIQUE,
    lender VARCHAR(120) NOT NULL,
    loan_type VARCHAR(24) NOT NULL,
    principal_paise BIGINT NOT NULL,
    annual_rate DECIMAL(8,4) NOT NULL,
    tenure_months INT NOT NULL,
    origination_date DATE NOT NULL,
    emi_day INT NOT NULL,
    emi_paise BIGINT NOT NULL,
    processing_fee_paise BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(10) NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_loan_owner (id,user_id),
    FOREIGN KEY (recurring_id,user_id) REFERENCES recurring_payments(id,user_id) ON DELETE CASCADE,
    INDEX ix_loan_owner (user_id,status),
    CHECK (principal_paise > 0 AND emi_paise > 0 AND processing_fee_paise >= 0),
    CHECK (annual_rate >= 0 AND annual_rate <= 100 AND tenure_months BETWEEN 1 AND 480 AND emi_day BETWEEN 1 AND 31),
    CHECK (status IN ('ACTIVE','CLOSED'))
) ENGINE=InnoDB;

CREATE TABLE loan_installments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    loan_id BIGINT NOT NULL,
    occurrence_id BIGINT NOT NULL UNIQUE,
    installment_number INT NOT NULL,
    principal_paise BIGINT NOT NULL,
    interest_paise BIGINT NOT NULL,
    balance_paise BIGINT NOT NULL,
    FOREIGN KEY (loan_id,user_id) REFERENCES loans(id,user_id) ON DELETE CASCADE,
    FOREIGN KEY (occurrence_id,user_id) REFERENCES payment_occurrences(id,user_id) ON DELETE CASCADE,
    UNIQUE KEY uq_loan_installment (loan_id,installment_number),
    CHECK (principal_paise >= 0 AND interest_paise >= 0 AND balance_paise >= 0)
) ENGINE=InnoDB;

CREATE TABLE loan_prepayments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    loan_id BIGINT NOT NULL,
    transaction_id BIGINT NULL UNIQUE,
    amount_paise BIGINT NOT NULL,
    paid_date DATE NOT NULL,
    strategy VARCHAR(16) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (loan_id,user_id) REFERENCES loans(id,user_id) ON DELETE CASCADE,
    FOREIGN KEY (transaction_id) REFERENCES financial_transactions(id) ON DELETE SET NULL,
    CHECK (amount_paise > 0),
    CHECK (strategy IN ('REDUCE_EMI','REDUCE_TENURE'))
) ENGINE=InnoDB;
