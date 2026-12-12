ALTER TABLE chat_user
    ADD COLUMN IF NOT EXISTS privacy_version integer,
    ADD COLUMN IF NOT EXISTS privacy_accepted_at timestamptz;

CREATE INDEX IF NOT EXISTS chat_message_retention_idx
    ON chat_message (sent_at, id) WHERE body IS NOT NULL;
