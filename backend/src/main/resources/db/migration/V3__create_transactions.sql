CREATE TABLE categories (
    code VARCHAR(30) PRIMARY KEY,
    name VARCHAR(40) NOT NULL UNIQUE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

INSERT INTO categories(code, name) VALUES
    ('FOOD', 'Food'), ('SHOPPING', 'Shopping'), ('TRAVEL', 'Travel'),
    ('EDUCATION', 'Education'), ('RENT', 'Rent'), ('BILLS', 'Bills'),
    ('ENTERTAINMENT', 'Entertainment'), ('HEALTHCARE', 'Healthcare'),
    ('SALARY', 'Salary'), ('FREELANCING', 'Freelancing'), ('OTHER', 'Other');

CREATE TABLE financial_transactions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    category_code VARCHAR(30) NOT NULL,
    amount DECIMAL(19,2) NOT NULL CHECK (amount > 0),
    type VARCHAR(10) NOT NULL CHECK (type IN ('INCOME', 'EXPENSE')),
    description VARCHAR(200) NOT NULL,
    transaction_date DATE NOT NULL,
    payment_method VARCHAR(20) NOT NULL,
    notes VARCHAR(1000) NOT NULL DEFAULT '',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_transaction_owner FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_transaction_category FOREIGN KEY (category_code) REFERENCES categories(code),
    INDEX ix_transaction_date (user_id, transaction_date, id),
    INDEX ix_transaction_category (user_id, category_code, type, transaction_date)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
