BEGIN;
ALTER TABLE chat_user ADD COLUMN IF NOT EXISTS google_subject varchar(255);
CREATE UNIQUE INDEX IF NOT EXISTS chat_user_google_subject_uq ON chat_user (google_subject);
COMMIT;
