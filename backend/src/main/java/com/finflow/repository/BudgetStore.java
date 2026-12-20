package com.finflow.repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class BudgetStore {
    public record Row(long id, String category, String categoryName, LocalDate month,
            BigDecimal amount, BigDecimal spent, BigDecimal previousSpent) {}

    private static final String SPENDING = """
            SELECT b.id, b.category_code, c.name, b.month_start, b.limit_amount,
                COALESCE(SUM(CASE WHEN t.transaction_date >= b.month_start THEN CASE WHEN t.classification='REFUND' THEN -t.amount ELSE t.amount END END), 0) AS spent,
                COALESCE(SUM(CASE WHEN t.transaction_date < b.month_start THEN CASE WHEN t.classification='REFUND' THEN -t.amount ELSE t.amount END END), 0) AS previous_spent
            FROM budgets b JOIN categories c ON c.code = b.category_code
            LEFT JOIN financial_transactions t ON t.user_id = b.user_id AND t.category_code = b.category_code
                AND ((t.type = 'EXPENSE' AND t.classification='NORMAL') OR t.classification='REFUND')
                AND t.transaction_date >= DATE_SUB(b.month_start, INTERVAL 1 MONTH)
                AND t.transaction_date < DATE_ADD(b.month_start, INTERVAL 1 MONTH)
            WHERE b.user_id = :owner AND b.month_start = :month
            """;
    private static final String GROUPING = """
            GROUP BY b.id, b.category_code, c.name, b.month_start, b.limit_amount
            ORDER BY c.name
            """;
    private final JdbcClient jdbc;

    public BudgetStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Row> list(long owner, LocalDate month) {
        return query(SPENDING + GROUPING, owner, month).query(BudgetStore::map).list();
    }

    public Optional<Row> category(long owner, LocalDate month, String code) {
        return query(SPENDING + " AND b.category_code = :category " + GROUPING, owner, month)
                .param("category", code).query(BudgetStore::map).optional();
    }

    public void save(long owner, LocalDate month, String category, BigDecimal amount) {
        jdbc.sql("""
                INSERT INTO budgets(user_id, month_start, category_code, limit_amount)
                VALUES (?, ?, ?, ?) AS fresh
                ON DUPLICATE KEY UPDATE limit_amount = fresh.limit_amount
                """).params(owner, month, category, amount).update();
    }

    public boolean delete(long owner, long id) {
        return jdbc.sql("DELETE FROM budgets WHERE user_id = ? AND id = ?").params(owner, id).update() == 1;
    }

    private JdbcClient.StatementSpec query(String sql, long owner, LocalDate month) {
        return jdbc.sql(sql).param("owner", owner).param("month", month);
    }

    private static Row map(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        return new Row(row.getLong("id"), row.getString("category_code"), row.getString("name"),
                row.getObject("month_start", LocalDate.class), row.getBigDecimal("limit_amount"),
                row.getBigDecimal("spent"), row.getBigDecimal("previous_spent"));
    }
}
