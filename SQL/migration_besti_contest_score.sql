-- Optional score issued by the contest. This is independent of team rating points.
ALTER TABLE besti_member_record ADD COLUMN IF NOT EXISTS contest_score integer;
