-- Apply to a database that already has the six Socialize chat tables.
BEGIN;

CREATE TABLE IF NOT EXISTS chat_credential (
    user_id uuid PRIMARY KEY REFERENCES chat_user(id),
    password_hash varchar(255) NOT NULL
);

ALTER TABLE chat_conversation_member ADD COLUMN IF NOT EXISTS last_read_message_id uuid;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'chat_conversation_member'::regclass
          AND conname = 'chat_member_last_read_fk'
    ) THEN
        ALTER TABLE chat_conversation_member ADD CONSTRAINT chat_member_last_read_fk
            FOREIGN KEY (last_read_message_id) REFERENCES chat_message(id);
    END IF;
END
$$;

CREATE UNIQUE INDEX IF NOT EXISTS chat_user_email_uq ON chat_user (email);
CREATE UNIQUE INDEX IF NOT EXISTS chat_interest_slug_uq ON chat_interest (slug);
CREATE UNIQUE INDEX IF NOT EXISTS chat_user_interest_pair_uq ON chat_user_interest (user_id, interest_id);
CREATE INDEX IF NOT EXISTS chat_interest_users_idx ON chat_user_interest (interest_id, user_id);

COMMIT;
