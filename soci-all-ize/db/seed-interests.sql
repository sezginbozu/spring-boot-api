BEGIN;

INSERT INTO public.chat_interest (id, slug, name, description, created_at)
VALUES
    ('fdd9f31c589e8259542c6ddc8a382b6e', 'board-games', 'Board games', 'Tabletop strategy and casual game nights.', CURRENT_TIMESTAMP),
    ('804fe408cda965578c9d274186cdbd7f', 'hiking', 'Hiking', 'Day hikes, local trails, and outdoor adventures.', CURRENT_TIMESTAMP),
    ('f9c7c224a00f417133a18de6d15bd213', 'digital-art', 'Digital art', 'Illustration and painting with digital tools.', CURRENT_TIMESTAMP),
    ('bc15793a40757128904f306f4297d8ee', 'baking', 'Baking', 'Bread, pastries, and desserts.', CURRENT_TIMESTAMP)
ON CONFLICT (slug) DO NOTHING;

INSERT INTO public.chat_user (id, username, email, display_name, created_at)
VALUES
    ('974f4a11434cab06dea1eb28776628f1', 'seed_alex', 'seed.alex@example.invalid', 'Alex (Demo)', CURRENT_TIMESTAMP),
    ('7508f84e500f2be046bf8aa6e6f1740d', 'seed_mina', 'seed.mina@example.invalid', 'Mina (Demo)', CURRENT_TIMESTAMP)
ON CONFLICT DO NOTHING;

INSERT INTO public.chat_user_interest (id, user_id, interest_id, created_at)
SELECT sample.id, chat_user.id, interest.id, CURRENT_TIMESTAMP
FROM (VALUES
    ('0d675a80cc6306747e52fa95a49767b3'::uuid, 'seed_alex', 'seed.alex@example.invalid', 'board-games'),
    ('8c15c2ff05b1081ea79f53359603ec06'::uuid, 'seed_alex', 'seed.alex@example.invalid', 'hiking'),
    ('b4f800ad779bcc797c0d840f157a09fd'::uuid, 'seed_mina', 'seed.mina@example.invalid', 'board-games'),
    ('60dca8d427f42a4f6568638d1bb41c51'::uuid, 'seed_mina', 'seed.mina@example.invalid', 'digital-art'),
    ('42059807711f5dec1216815640470c0b'::uuid, 'seed_mina', 'seed.mina@example.invalid', 'baking')
) AS sample(id, username, email, slug)
JOIN public.chat_user AS chat_user USING (username, email)
JOIN public.chat_interest AS interest USING (slug)
ON CONFLICT (user_id, interest_id) DO NOTHING;

COMMIT;
