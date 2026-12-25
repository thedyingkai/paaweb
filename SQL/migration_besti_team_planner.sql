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
  state varchar(12) NOT NULL,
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
-- A berth can be allocated before an official registration is filed.
ALTER TABLE besti_plan_entry DROP CONSTRAINT IF EXISTS besti_plan_entry_state_check,
  ADD CONSTRAINT besti_plan_entry_state_check CHECK
    (state IN ('applied','quota','signed','wildcard','star','skip','attended','absent'));
-- Read-only names from Nowcoder. A change of roster keeps the same team and
-- a different lineup number. No applications, points or team roles are created.
CREATE TABLE IF NOT EXISTS besti_plan_roster (
  season smallint NOT NULL CHECK (season BETWEEN 2000 AND 2100),
  kind varchar(12) NOT NULL CHECK (kind IN ('winter','summer')),
  subject_id bigint NOT NULL CHECK (subject_id > 0),
  team_name text NOT NULL DEFAULT '',
  lineup smallint NOT NULL DEFAULT 1 CHECK (lineup > 0),
  seat smallint NOT NULL CHECK (seat BETWEEN 1 AND 3),
  member_uid bigint NOT NULL CHECK (member_uid > 0),
  member_name text NOT NULL CHECK (btrim(member_name) <> ''),
  source_contest bigint NOT NULL CHECK (source_contest > 0),
  user_id bigint REFERENCES users(user_id) ON DELETE SET NULL,
  PRIMARY KEY(season,kind,subject_id,lineup,seat),
  UNIQUE(season,kind,subject_id,lineup,member_uid),
  CHECK ((kind='winter' AND subject_id=member_uid AND team_name='' AND seat=1 AND lineup=1)
       OR (kind='summer' AND team_name<>''))
);
-- Keep round ids and any attendance records when correcting the original seed.
UPDATE besti_plan_round SET season=2027,version=version+1
WHERE season=2026 AND kind='winter' AND starts IN
  (DATE '2027-01-27',DATE '2027-01-29',DATE '2027-02-01',
   DATE '2027-02-03',DATE '2027-02-15',DATE '2027-02-17');
INSERT INTO besti_plan_round(season,kind,label,starts,event_id,sort_order)
SELECT 2027,'winter','第 '||s.i||' 场',s.d,e.event_id,s.i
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
-- Both Finals close the preceding regional season. Do not reuse the ICPC dates for CCPC.
INSERT INTO besti_plan_round(season,kind,label,starts,ends)
VALUES (2026,'regional','ICPC EC-Final 杭州',DATE '2027-01-26',DATE '2027-01-28')
ON CONFLICT DO NOTHING;
INSERT INTO besti_plan_round(season,kind,label)
VALUES (2026,'regional','CCPCF')
ON CONFLICT DO NOTHING;
COMMIT;
