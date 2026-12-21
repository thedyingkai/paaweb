BEGIN;
SET LOCAL lock_timeout = '5s';
ALTER TABLE event DROP CONSTRAINT IF EXISTS event_signup_mode_check;
ALTER TABLE event ADD CONSTRAINT event_signup_mode_check
    CHECK (signup_mode IN ('open', 'roster', 'squad'));
COMMIT;
