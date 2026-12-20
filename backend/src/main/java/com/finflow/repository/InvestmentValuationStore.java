package com.finflow.repository;

import com.finflow.dto.InvestmentDtos.Holding;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class InvestmentValuationStore {
    private final JdbcTemplate jdbc;

    public InvestmentValuationStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Valuation(Instant observedAt, BigDecimal marketValue, BigDecimal investedAmount, BigDecimal quantity) {}

    public void record(long owner, Holding holding) {
        if (holding.marketValue() == null || holding.valuationAt() == null) return;
        jdbc.update("""
                INSERT INTO investment_valuation_history
                    (investment_id, observed_at, market_value, invested_amount, quantity, valuation_source)
                SELECT id, ?, ?, ?, ?, ? FROM investments WHERE id=? AND user_id=? AND deleted_at IS NULL
                ON DUPLICATE KEY UPDATE market_value=investment_valuation_history.market_value
                """, Timestamp.from(holding.valuationAt()), holding.marketValue(), holding.investedAmount(),
                holding.quantity(), holding.valuationSource(), holding.id(), owner);
    }

    public Optional<Valuation> before(long owner, long investmentId, Instant opening) {
        return jdbc.query("""
                SELECT h.observed_at, h.market_value, h.invested_amount, h.quantity
                FROM investment_valuation_history h
                JOIN investments i ON i.id=h.investment_id
                WHERE i.user_id=? AND i.id=? AND h.observed_at < ?
                ORDER BY h.observed_at DESC LIMIT 1
                """, (rs, row) -> new Valuation(rs.getTimestamp("observed_at").toInstant(),
                rs.getBigDecimal("market_value"), rs.getBigDecimal("invested_amount"), rs.getBigDecimal("quantity")),
                owner, investmentId, Timestamp.from(opening)).stream().findFirst();
    }
}
