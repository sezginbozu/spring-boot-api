ALTER TABLE chat_message ADD COLUMN IF NOT EXISTS attachment_kind varchar(5);
CREATE INDEX IF NOT EXISTS chat_message_retention_idx ON chat_message (sent_at, id);
CREATE INDEX IF NOT EXISTS chat_message_reply_idx ON chat_message (reply_to_id);
CREATE INDEX IF NOT EXISTS chat_member_read_marker_idx ON chat_conversation_member (last_read_message_id);
