BEGIN;
CREATE TABLE IF NOT EXISTS besti_result_board (
    slug text PRIMARY KEY,
    summary jsonb NOT NULL CHECK (jsonb_typeof(summary) = 'object')
);
CREATE TABLE IF NOT EXISTS besti_result_entry (
    board_slug text NOT NULL REFERENCES besti_result_board(slug) ON DELETE CASCADE,
    entry_key text NOT NULL,
    sort_order integer NOT NULL,
    detail jsonb NOT NULL CHECK (jsonb_typeof(detail) = 'object'),
    PRIMARY KEY (board_slug, entry_key)
);
-- Personal identifiers are never included in the published standings JSON.
CREATE TABLE IF NOT EXISTS besti_result_participant (
    board_slug text NOT NULL,
    entry_key text NOT NULL,
    member_index integer NOT NULL,
    school text NOT NULL,
    real_name text NOT NULL,
    student_number text,
    PRIMARY KEY (board_slug, entry_key, member_index),
    FOREIGN KEY (board_slug, entry_key) REFERENCES besti_result_entry(board_slug, entry_key) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS besti_result_person_name ON besti_result_participant(school, real_name, board_slug);
COMMIT;
