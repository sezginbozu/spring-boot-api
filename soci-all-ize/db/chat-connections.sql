CREATE TABLE IF NOT EXISTS chat_connection (
    id varchar(73) PRIMARY KEY,
    requester uuid NOT NULL REFERENCES chat_user(id),
    recipient uuid NOT NULL REFERENCES chat_user(id),
    status varchar(16) NOT NULL,
    conversation_id uuid UNIQUE REFERENCES chat_conversation(id),
    topics varchar(2000),
    warning_until timestamptz,
    CHECK (requester <> recipient)
);
CREATE INDEX IF NOT EXISTS chat_connection_requester_idx ON chat_connection (requester);
CREATE INDEX IF NOT EXISTS chat_connection_recipient_idx ON chat_connection (recipient);

ALTER TABLE chat_connection ADD COLUMN IF NOT EXISTS off_topic_since timestamptz;
