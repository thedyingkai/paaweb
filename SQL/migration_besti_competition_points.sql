-- Store the scored events with their totals, including term-specific snapshots.
BEGIN;
ALTER TABLE besti_member_record ADD COLUMN IF NOT EXISTS award_division varchar(24);
ALTER TABLE rating_composition ADD COLUMN IF NOT EXISTS competition_details text NOT NULL DEFAULT '[]';
ALTER TABLE rating_term_record ADD COLUMN IF NOT EXISTS competition_details text NOT NULL DEFAULT '[]';
COMMIT;
