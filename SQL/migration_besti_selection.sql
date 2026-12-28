-- Apply after migration_besti_team_planner.sql. The protected original is imported separately.
BEGIN;
SET LOCAL lock_timeout = '5s';
CREATE TABLE IF NOT EXISTS besti_internal_document (
    kind text PRIMARY KEY CHECK(kind='reimbursement'),
    original_pdf bytea NOT NULL CHECK(octet_length(original_pdf)>0)
);
ALTER TABLE besti_plan_entry ADD COLUMN IF NOT EXISTS trained_at timestamp,
  ADD COLUMN IF NOT EXISTS lineup text,
  ADD COLUMN IF NOT EXISTS verified_by bigint REFERENCES users(user_id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS verified_at timestamptz,
  ADD COLUMN IF NOT EXISTS played boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS substitute boolean NOT NULL DEFAULT false;
ALTER TABLE besti_plan_round ADD COLUMN IF NOT EXISTS invitational boolean NOT NULL DEFAULT true;

ALTER TABLE besti_plan_team ADD COLUMN IF NOT EXISTS first_invite date;
-- Backfill only explicit past appearances. An application or star request alone is insufficient.
UPDATE besti_plan_entry p SET played=true
FROM besti_plan_round r WHERE p.round_id=r.id AND r.kind IN ('invite','regional')
  AND NOT r.practice AND r.starts <= (now() AT TIME ZONE 'Asia/Shanghai')::date
  AND (p.state='attended' OR (p.state='star' AND p.ranking IS NOT NULL));
UPDATE besti_plan_team t SET first_invite=x.first_day
FROM (
  SELECT p.team_id,min(r.starts) AS first_day
  FROM besti_plan_entry p JOIN besti_plan_round r ON p.round_id=r.id
  WHERE r.kind='invite' AND r.invitational AND NOT r.practice AND r.starts <= (now() AT TIME ZONE 'Asia/Shanghai')::date
    AND (p.state='attended' OR (p.state='star' AND p.ranking IS NOT NULL))
  GROUP BY p.team_id
) x WHERE t.kind='invite' AND t.id=x.team_id AND t.first_invite IS NULL;
CREATE TABLE IF NOT EXISTS besti_selection_batch (
    id bigserial PRIMARY KEY, season integer NOT NULL, label varchar(60) NOT NULL,
    cutoff timestamp NOT NULL, review_end timestamp NOT NULL CHECK(review_end>cutoff),
    created_by bigint REFERENCES users(user_id) ON DELETE SET NULL,
    confirmed_at timestamptz, confirmed_by bigint REFERENCES users(user_id) ON DELETE SET NULL,
    standings jsonb, UNIQUE(season,label),
    CHECK((confirmed_at IS NULL)=(standings IS NULL))
);
CREATE TABLE IF NOT EXISTS besti_winter_makeup (
    season integer NOT NULL, user_id bigint REFERENCES users(user_id) ON DELETE CASCADE,
    sessions integer NOT NULL CHECK(sessions BETWEEN 1 AND 4), approved_by bigint REFERENCES users(user_id) ON DELETE SET NULL,
    approved_at timestamp NOT NULL DEFAULT (now() AT TIME ZONE 'Asia/Shanghai'), PRIMARY KEY(season,user_id)
);
-- Publish only confirmed station capacities. NULL means that no allocation is known.
ALTER TABLE besti_plan_round ADD COLUMN IF NOT EXISTS seats integer CHECK(seats>=0);
ALTER TABLE besti_plan_entry ADD COLUMN IF NOT EXISTS quota_source varchar(90),
    ADD COLUMN IF NOT EXISTS quota_conditions varchar(240),
    ADD COLUMN IF NOT EXISTS quota_owner varchar(90);
CREATE OR REPLACE VIEW besti_plan_vp_conflict AS
SELECT v.id AS round_id, e.team_id, string_agg(DISTINCT r.label,'、' ORDER BY r.label) AS contests
FROM besti_plan_round v
JOIN besti_plan_round r ON r.season=v.season AND r.kind=v.kind AND NOT r.practice
  AND r.starts<=coalesce(v.ends,v.starts) AND v.starts<=coalesce(r.ends,r.starts)
JOIN besti_plan_entry e ON e.round_id=r.id AND e.state IN ('signed','star','attended')
WHERE v.kind IN ('invite','regional') AND v.practice AND e.team_id IS NOT NULL
GROUP BY v.id,e.team_id;
COMMIT;
