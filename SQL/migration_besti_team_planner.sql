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
    (state IN ('applied','quota','signed','wildcard','star','skip','attended','absent','official'));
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

-- Issue the spring schedule once per season. An edited or cancelled week must
-- never come back on a later migration, registration or team creation.
CREATE TABLE IF NOT EXISTS besti_plan_vp_season (
  season smallint PRIMARY KEY
);
INSERT INTO besti_plan_vp_season SELECT DISTINCT season FROM besti_plan_round
  WHERE practice ON CONFLICT DO NOTHING;

CREATE OR REPLACE FUNCTION besti_plan_seed_vp(y integer) RETURNS void LANGUAGE plpgsql AS $$
DECLARE
  first_week date := date_trunc('week',make_date(y,3,9)::timestamp)::date;
BEGIN
  IF y < 2027 THEN RETURN; END IF;
  INSERT INTO besti_plan_vp_season VALUES(y) ON CONFLICT DO NOTHING;
  IF NOT FOUND THEN RETURN; END IF;
  INSERT INTO besti_plan_round(season,kind,label,starts,ends,practice,sort_order)
  SELECT y,'invite','训练 '||i,first_week + 7*(i-1),first_week + 7*(i-1)+6,true,i
  FROM generate_series(1,13) i ON CONFLICT DO NOTHING;
END $$;
CREATE OR REPLACE FUNCTION besti_plan_on_season() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  PERFORM besti_plan_seed_vp(NEW.season);
  RETURN NULL;
END $$;
DROP TRIGGER IF EXISTS besti_plan_new_round ON besti_plan_round;
CREATE TRIGGER besti_plan_new_round AFTER INSERT ON besti_plan_round
  FOR EACH ROW WHEN (NOT NEW.practice) EXECUTE FUNCTION besti_plan_on_season();
DROP TRIGGER IF EXISTS besti_plan_new_team ON besti_plan_team;
CREATE TRIGGER besti_plan_new_team AFTER INSERT ON besti_plan_team
  FOR EACH ROW EXECUTE FUNCTION besti_plan_on_season();
SELECT besti_plan_seed_vp(season) FROM (
  SELECT season FROM besti_plan_team UNION SELECT season FROM besti_plan_round WHERE NOT practice
) s WHERE season>=2027;

-- Keep the original IDs and all attendance when upgrading single-day VP slots.
UPDATE besti_plan_round SET starts=date_trunc('week',starts::timestamp)::date,
  ends=date_trunc('week',starts::timestamp)::date+6,version=version+1
WHERE practice AND kind='invite' AND starts IS NOT NULL AND (ends IS NULL OR starts=ends);

-- Only confirmed registrations by this exact team count, inclusive of both
-- endpoints of a multi-day contest. The view follows cancellations and edits.
CREATE OR REPLACE VIEW besti_plan_vp_conflict AS
SELECT v.id AS round_id, e.team_id, string_agg(DISTINCT r.label,'、' ORDER BY r.label) AS contests
FROM besti_plan_round v
JOIN besti_plan_round r ON r.season=v.season AND r.kind=v.kind AND NOT r.practice
  AND r.starts<=coalesce(v.ends,v.starts) AND v.starts<=coalesce(r.ends,r.starts)
JOIN besti_plan_entry e ON e.round_id=r.id AND e.state IN ('signed','star','attended')
WHERE v.kind IN ('invite','regional') AND v.practice AND e.team_id IS NOT NULL
GROUP BY v.id,e.team_id;

-- The original worksheet used attendance for competition-only notes.
-- Keep the original data when a conflict disappears. A manual correction
-- takes precedence. Standalone historical notes remain explicit records.
ALTER TABLE besti_plan_entry ADD COLUMN IF NOT EXISTS auto_conflict boolean NOT NULL DEFAULT false;
UPDATE besti_plan_entry p SET state='official',version=p.version+1,
  auto_conflict=EXISTS(SELECT 1 FROM besti_plan_vp_conflict c WHERE c.round_id=p.round_id AND c.team_id=p.team_id)
FROM besti_plan_round v
WHERE v.id=p.round_id AND v.practice AND v.season=2026 AND v.kind='invite'
  AND p.state='attended' AND p.version=1 AND p.updated_by IS NULL
  AND p.image_id IS NULL AND p.image_data IS NULL AND p.ranking IS NULL AND p.practice_name='' AND p.award=''
  AND p.note IN ('3 / 3 参加比赛','1 / 3 参加比赛','3 / 3 参加校内比赛');

-- Source data stays separate from personal registrations and manual corrections.
CREATE TABLE IF NOT EXISTS besti_plan_winter_feed (
  round_id bigint PRIMARY KEY REFERENCES besti_plan_round(id) ON DELETE CASCADE,
  contest_id bigint NOT NULL UNIQUE,
  starts_at timestamp NOT NULL,
  ends_at timestamp NOT NULL CHECK (ends_at>starts_at),
  published boolean NOT NULL,
  checked_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS besti_plan_winter_result (
  round_id bigint NOT NULL REFERENCES besti_plan_winter_feed(round_id) ON DELETE CASCADE,
  uid bigint NOT NULL,
  attended boolean NOT NULL,
  PRIMARY KEY(round_id,uid)
);
CREATE OR REPLACE VIEW besti_plan_winter_users AS
SELECT p.event_id, min(p.user_id) AS user_id, trim(p.contest_account) AS uid
FROM signup_personal p JOIN event e ON e.event_id=p.event_id
WHERE p.status='approved' AND e.signup_mode='squad' AND e.type='NOWCODER' AND e.is_team=0
  AND trim(p.contest_account) ~ '^[1-9][0-9]{0,17}$'
GROUP BY p.event_id,trim(p.contest_account)
HAVING count(DISTINCT p.user_id)=1;
COMMIT;
