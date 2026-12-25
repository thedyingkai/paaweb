-- Private season planner. This does not modify registrations, rating, or honors.
BEGIN;
SET LOCAL lock_timeout = '5s';
CREATE TABLE IF NOT EXISTS besti_plan_round (
  id bigserial PRIMARY KEY,
  season smallint NOT NULL CHECK (season BETWEEN 2000 AND 2100),
  kind varchar(12) NOT NULL CHECK (kind IN ('winter','summer','invite','online','regional')),
  label varchar(60) NOT NULL,
  starts date, ends date,
  practice boolean NOT NULL DEFAULT false,
  event_id bigint REFERENCES event(event_id) ON DELETE RESTRICT,
  sort_order int NOT NULL DEFAULT 0,
  version int NOT NULL DEFAULT 1,
  CHECK (ends IS NULL OR (starts IS NOT NULL AND starts <= ends)),
  CHECK (event_id IS NULL OR kind='winter'),
  UNIQUE(season,kind,label,practice)
);
CREATE TABLE IF NOT EXISTS besti_plan_team (
  id bigserial PRIMARY KEY,
  season smallint NOT NULL CHECK (season BETWEEN 2000 AND 2100),
  kind varchar(12) NOT NULL CHECK (kind IN ('summer','invite','online','regional')),
  name varchar(90) NOT NULL,
  english varchar(120) NOT NULL DEFAULT '',
  captain bigint REFERENCES users(user_id) ON DELETE SET NULL,
  captain_name varchar(60) NOT NULL,
  first_id bigint REFERENCES users(user_id) ON DELETE SET NULL,
  first_name varchar(60) NOT NULL DEFAULT '',
  second_id bigint REFERENCES users(user_id) ON DELETE SET NULL,
  second_name varchar(60) NOT NULL DEFAULT '',
  note varchar(240) NOT NULL DEFAULT '',
  recruiting boolean NOT NULL DEFAULT false,
  version int NOT NULL DEFAULT 1,
  UNIQUE(season,kind,name)
);
-- Individual round ranks stay in besti_plan_entry. The official overall
-- standing cannot be recomputed from those ranks alone.
ALTER TABLE besti_plan_team ADD COLUMN IF NOT EXISTS series_rank integer CHECK (series_rank > 0);
CREATE TABLE IF NOT EXISTS besti_plan_entry (
  id bigserial PRIMARY KEY,
  round_id bigint NOT NULL REFERENCES besti_plan_round(id) ON DELETE RESTRICT,
  team_id bigint REFERENCES besti_plan_team(id) ON DELETE RESTRICT,
  personal_id bigint REFERENCES users(user_id) ON DELETE CASCADE,
  state varchar(12) NOT NULL CHECK (state IN ('applied','signed','wildcard','star','skip','attended','absent')),
  ranking integer CHECK (ranking > 0),
  award varchar(12) NOT NULL DEFAULT '',
  note varchar(240) NOT NULL DEFAULT '',
  practice_name varchar(100) NOT NULL DEFAULT '',
  image_id uuid UNIQUE,
  media_type varchar(24),
  image_data bytea,
  updated_by bigint REFERENCES users(user_id) ON DELETE SET NULL,
  updated_at timestamptz NOT NULL DEFAULT now(),
  version int NOT NULL DEFAULT 1,
  CHECK ((team_id IS NULL) <> (personal_id IS NULL)),
  UNIQUE(round_id,team_id),
  UNIQUE(round_id,personal_id)
);
-- The first season uses the squad event's real registration list and six sessions.
INSERT INTO besti_plan_round(season,kind,label,starts,event_id,sort_order)
SELECT 2026,'winter','第 '||s.i||' 场',s.d,e.event_id,s.i
FROM (VALUES (1,DATE '2027-01-27'),(2,DATE '2027-01-29'),(3,DATE '2027-02-01'),
             (4,DATE '2027-02-03'),(5,DATE '2027-02-15'),(6,DATE '2027-02-17')) s(i,d)
LEFT JOIN event e ON e.signup_mode='squad' AND e.type='NOWCODER' AND e.is_team=0
  AND e.name LIKE '2027%牛客寒假%' AND e.event_start::date='2027-01-27'
ON CONFLICT DO NOTHING;
INSERT INTO besti_plan_round(season,kind,label,starts,sort_order)
SELECT 2026,'summer','第 '||i||' 场',d,i
FROM (VALUES (1,DATE '2026-07-17'),(2,DATE '2026-07-22'),(3,DATE '2026-07-24'),
             (4,DATE '2026-07-29'),(5,DATE '2026-07-31'),(6,DATE '2026-08-05'),
             (7,DATE '2026-08-07'),(8,DATE '2026-08-12'),(9,DATE '2026-08-14'),
             (10,DATE '2026-08-19')) s(i,d)
ON CONFLICT (season,kind,label,practice) DO UPDATE SET starts=EXCLUDED.starts,
 version=besti_plan_round.version+1
 WHERE besti_plan_round.starts IS NULL AND besti_plan_round.version=1;
COMMIT;
