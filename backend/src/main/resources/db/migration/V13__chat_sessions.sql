ALTER TABLE chat_messages
    ADD COLUMN session_id CHAR(36) NULL,
    ADD INDEX ix_chat_session (conversation_id, session_id, id);
