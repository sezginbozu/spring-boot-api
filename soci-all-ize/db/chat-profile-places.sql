ALTER TABLE chat_user
    ADD COLUMN IF NOT EXISTS place_current varchar(100),
    ADD COLUMN IF NOT EXISTS place_past varchar(100),
    ADD COLUMN IF NOT EXISTS place_upcoming varchar(100),
    ADD COLUMN IF NOT EXISTS place_wishlist varchar(100),
    ADD COLUMN IF NOT EXISTS place_share boolean;
