package com.finflow.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CategoryRuleStore {
    private final JdbcTemplate jdbc;
    private final ConcurrentHashMap<Long, CachedRules> cache = new ConcurrentHashMap<>();
    private record CachedRules(List<Rule> rules, Instant expiresAt) {}
    public record Rule(long id, String matchType, String pattern, String category, String direction,
                       int priority, String source, BigDecimal confidence) {}

    public CategoryRuleStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<Rule> rules(long owner) {
        Instant now = Instant.now();
        boolean writing = org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
                && !org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly();
        var cached = cache.get(owner);
        if (!writing && cached != null && cached.expiresAt().isAfter(now)) return cached.rules();
        var rows = jdbc.query("""
                SELECT id,match_type,pattern,category_code,direction,priority,source,confidence
                FROM category_rules WHERE user_id IS NULL OR user_id=?
                """, (rs, n) -> new Rule(rs.getLong("id"), rs.getString("match_type"), rs.getString("pattern"),
                rs.getString("category_code"), rs.getString("direction"), rs.getInt("priority"),
                rs.getString("source"), rs.getBigDecimal("confidence")), owner);
        if (cache.size() >= 500) cache.entrySet().removeIf(e -> e.getValue().expiresAt().isBefore(now));
        if (!writing && cache.size() < 500) cache.put(owner, new CachedRules(rows, now.plusSeconds(300)));
        return rows;
    }

    public long upsert(long owner, String merchant, String category, String direction, String source, BigDecimal confidence) {
        jdbc.update("""
                INSERT INTO category_rules(user_id,match_type,pattern,category_code,direction,priority,source,confidence)
                VALUES (?,'EXACT_MERCHANT',?,?,?,200,?,?)
                ON DUPLICATE KEY UPDATE category_code=VALUES(category_code), confidence=VALUES(confidence)
                """, owner, merchant, category, direction, source, confidence);
        cache.remove(owner);
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void afterCommit() { cache.remove(owner); }
                    });
        }
        return jdbc.queryForObject("""
                SELECT id FROM category_rules WHERE user_id=? AND match_type='EXACT_MERCHANT'
                AND pattern=? AND direction=? AND source=?
                """, Long.class, owner, merchant, direction, source);
    }
}
