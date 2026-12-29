-- Batch metadata only. Uploaded files and unmatched names are never persisted here.
BEGIN;
CREATE TABLE IF NOT EXISTS besti_result_import (
    id bigserial PRIMARY KEY,
    actor_id bigint NOT NULL REFERENCES users(user_id),
    family varchar(40) NOT NULL,
    imported integer NOT NULL CHECK (imported > 0),
    linked integer NOT NULL CHECK (linked >= 0),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
ALTER TABLE besti_member_record ADD COLUMN IF NOT EXISTS import_batch_id bigint REFERENCES besti_result_import(id);
-- Keep the verified identity out of public record payloads. A changed account
-- cannot inherit an award that was granted to a different student.
CREATE TABLE IF NOT EXISTS besti_result_identity (
    batch_id bigint NOT NULL REFERENCES besti_result_import(id),
    user_id bigint NOT NULL REFERENCES users(user_id),
    real_name text NOT NULL,
    student_number text NOT NULL,
    PRIMARY KEY(batch_id,user_id)
);
CREATE INDEX IF NOT EXISTS besti_result_import_members
    ON besti_member_record(import_batch_id) WHERE import_batch_id IS NOT NULL;
COMMIT;
