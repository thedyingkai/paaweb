BEGIN;
-- Images are private parts of a post or reply. Removing the parent also removes the bytes.
CREATE TABLE IF NOT EXISTS besti_forum_image (
    id uuid PRIMARY KEY,
    topic_id bigint REFERENCES besti_forum_topic(id) ON DELETE CASCADE,
    reply_id bigint REFERENCES besti_forum_reply(id) ON DELETE CASCADE,
    media_type text NOT NULL CHECK (media_type IN ('image/png', 'image/jpeg')),
    image_data bytea NOT NULL CHECK (octet_length(image_data) BETWEEN 1 AND 5242880),
    CHECK (num_nonnulls(topic_id, reply_id) = 1)
);
CREATE INDEX IF NOT EXISTS besti_forum_image_topic ON besti_forum_image(topic_id) WHERE topic_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS besti_forum_image_reply ON besti_forum_image(reply_id) WHERE reply_id IS NOT NULL;
COMMIT;
