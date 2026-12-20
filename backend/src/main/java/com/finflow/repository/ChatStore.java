package com.finflow.repository;

import com.finflow.dto.ChatDtos.Reply;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ChatStore {
    private final JdbcClient jdbc;

    public ChatStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Reply> recent(long owner) {
        return jdbc.sql("""
                SELECT m.question, m.answer, m.source FROM chat_messages m
                JOIN chat_conversations c ON m.conversation_id = c.id
                WHERE c.user_id = ? ORDER BY m.id DESC LIMIT 30
                """).param(owner).query(Reply.class).list().reversed();
    }

    public List<Reply> session(long owner, java.util.UUID sessionId) {
        return jdbc.sql("""
                SELECT m.question, m.answer, m.source FROM chat_messages m
                JOIN chat_conversations c ON m.conversation_id = c.id
                WHERE c.user_id = ? AND m.session_id = ? ORDER BY m.id
                """).params(owner, sessionId.toString()).query(Reply.class).list();
    }

    public List<Reply> previous(long owner, java.util.UUID sessionId) {
        return jdbc.sql("""
                SELECT m.question, m.answer, m.source FROM chat_messages m
                JOIN chat_conversations c ON m.conversation_id = c.id
                WHERE c.user_id = ? AND (m.session_id IS NULL OR m.session_id <> ?) ORDER BY m.id
                """).params(owner, sessionId.toString()).query(Reply.class).list();
    }

    @Transactional
    public void save(long owner, Reply reply, java.util.UUID sessionId) {
        jdbc.sql("""
                INSERT INTO chat_conversations(user_id) VALUES (?)
                ON DUPLICATE KEY UPDATE updated_at = CURRENT_TIMESTAMP(6)
                """).param(owner).update();
        jdbc.sql("""
                INSERT INTO chat_messages(conversation_id, question, answer, source, session_id)
                SELECT id, ?, ?, ?, ? FROM chat_conversations WHERE user_id = ?
                """).params(reply.question(), reply.answer(), reply.source(), sessionId == null ? null : sessionId.toString(), owner).update();
    }
}
