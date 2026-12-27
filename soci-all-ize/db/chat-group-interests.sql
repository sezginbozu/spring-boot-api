CREATE TABLE IF NOT EXISTS chat_conversation_interest (
    conversation_id uuid NOT NULL REFERENCES chat_conversation(id),
    interest_id uuid NOT NULL REFERENCES chat_interest(id),
    PRIMARY KEY (conversation_id, interest_id)
);

CREATE INDEX IF NOT EXISTS chat_conversation_interest_interest_idx
    ON chat_conversation_interest (interest_id, conversation_id);
