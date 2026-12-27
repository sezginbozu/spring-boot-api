ALTER TABLE chat_conversation_member
    ADD COLUMN IF NOT EXISTS scope_warnings integer NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS last_scope_warning_attempt uuid;
