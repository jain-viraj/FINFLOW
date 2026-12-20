CREATE TABLE goal_transfers (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    goal_id BIGINT NULL,
    goal_name VARCHAR(120) NOT NULL,
    kind VARCHAR(20) NOT NULL,
    amount DECIMAL(30,2) NOT NULL CHECK (amount <> 0),
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    FOREIGN KEY (goal_id) REFERENCES financial_goals(id) ON DELETE SET NULL,
    INDEX ix_transfer_owner (user_id, created_at, id),
    INDEX ix_transfer_goal (goal_id, id)
) ENGINE=InnoDB;

INSERT INTO goal_transfers(user_id, goal_id, goal_name, kind, amount, created_at)
SELECT user_id, id, name, 'OPENING', initial_saved, created_at FROM financial_goals WHERE initial_saved > 0;

INSERT INTO goal_transfers(user_id, goal_id, goal_name, kind, amount, created_at)
SELECT g.user_id, g.id, g.name, 'CONTRIBUTION', c.amount, c.created_at
FROM goal_contributions c JOIN financial_goals g ON g.id = c.goal_id ORDER BY c.id;
