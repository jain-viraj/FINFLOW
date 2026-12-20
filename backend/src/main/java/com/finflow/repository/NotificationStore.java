package com.finflow.repository;

import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class NotificationStore {
    public record Entry(long id, String kind, String title, String message, Instant createdAt, boolean read) {}
    private final JdbcClient jdbc;

    public NotificationStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void publish(long owner, String kind, String key, String title, String message) {
        jdbc.sql("""
                INSERT INTO notifications(user_id, kind, subject_key, title, message)
                VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE id = id
                """).params(owner, kind, key, title, message).update();
    }

    public List<Entry> recent(long owner) {
        return jdbc.sql("""
                SELECT id, kind, title, message, created_at, read_at FROM notifications
                WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT 50
                """).param(owner).query((row, index) -> new Entry(row.getLong("id"), row.getString("kind"),
                row.getString("title"), row.getString("message"), row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("read_at") != null)).list();
    }

    public boolean markRead(long owner, long id) {
        return jdbc.sql("""
                UPDATE notifications SET read_at = COALESCE(read_at, CURRENT_TIMESTAMP(6))
                WHERE user_id = ? AND id = ?
                """).params(owner, id).update() == 1;
    }
}
