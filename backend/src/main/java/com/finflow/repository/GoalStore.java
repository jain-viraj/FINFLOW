package com.finflow.repository;

import com.finflow.dto.GoalDtos.ContributionEntry;
import com.finflow.dto.GoalDtos.Input;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class GoalStore {
    public record Row(long id, String name, String description, BigDecimal target,
            BigDecimal initialSaved, LocalDate targetDate, BigDecimal saved) {}

    private static final String TOTALS = """
            SELECT g.*, COALESCE(
                (SELECT SUM(c.amount) FROM goal_transfers c WHERE c.goal_id = g.id), 0) AS saved
            FROM financial_goals g WHERE g.user_id = :owner
            """;

    private final JdbcClient jdbc;

    public GoalStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Row> list(long owner) {
        return jdbc.sql(TOTALS + " ORDER BY g.target_date, g.id")
                .param("owner", owner).query(GoalStore::map).list();
    }

    public Optional<Row> find(long owner, long id) {
        return jdbc.sql(TOTALS + " AND g.id = :id")
                .param("owner", owner).param("id", id).query(GoalStore::map).optional();
    }

    public long create(long owner, Input input) {
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO financial_goals(user_id, name, description, target_amount, initial_saved, target_date)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(owner, input.name().strip(), description(input), input.targetAmount(),
                input.initialSaved(), input.targetDate()).update(key);
        return java.util.Objects.requireNonNull(key.getKey()).longValue();
    }

    public void update(long owner, long id, Input input) {
        jdbc.sql("""
                UPDATE financial_goals SET name = ?, description = ?, target_amount = ?, initial_saved = ?, target_date = ?
                WHERE user_id = ? AND id = ?
                """).params(input.name().strip(), description(input), input.targetAmount(),
                input.initialSaved(), input.targetDate(), owner, id).update();
    }

    public boolean delete(long owner, long id) {
        return jdbc.sql("DELETE FROM financial_goals WHERE user_id = ? AND id = ?")
                .params(owner, id).update() == 1;
    }

    public void recordTransfer(long owner, long id, String kind, BigDecimal amount) {
        if (amount.signum() == 0) return;
        jdbc.sql("""
                INSERT INTO goal_transfers(user_id, goal_id, goal_name, kind, amount)
                SELECT user_id, id, name, ?, ? FROM financial_goals WHERE user_id = ? AND id = ?
                """).params(kind, amount, owner, id).update();
    }

    public BigDecimal reserved(long owner) {
        return jdbc.sql("SELECT COALESCE(SUM(amount), 0) FROM goal_transfers WHERE user_id = ? AND goal_id IS NOT NULL")
                .param(owner).query(BigDecimal.class).single();
    }

    public List<ContributionEntry> contributions(long owner, Long id, int page) {
        return jdbc.sql("""
                SELECT id, amount, created_at, goal_name, kind FROM goal_transfers
                WHERE user_id = :owner AND (:goal IS NULL OR goal_id = :goal)
                ORDER BY created_at DESC, id DESC LIMIT 50 OFFSET :offset
                """).param("owner", owner).param("goal", id, java.sql.Types.BIGINT).param("offset", page * 50L)
                .query((row, index) -> new ContributionEntry(row.getLong("id"), row.getBigDecimal("amount"),
                        row.getTimestamp("created_at").toInstant(), row.getString("goal_name"), row.getString("kind"))).list();
    }
    private static String description(Input input) {
        return input.description() == null ? "" : input.description().strip();
    }

    private static Row map(ResultSet row, int index) throws SQLException {
        return new Row(row.getLong("id"), row.getString("name"), row.getString("description"),
                row.getBigDecimal("target_amount"), row.getBigDecimal("initial_saved"),
                row.getObject("target_date", LocalDate.class), row.getBigDecimal("saved"));
    }
}
