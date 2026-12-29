"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import {
  Alert,
  Button,
  Checkbox,
  Empty,
  Input,
  InputNumber,
  Image as AntImage,
  Modal,
  Popconfirm,
  Radio,
  Select,
  Spin,
  Tag,
  message,
} from "antd";
import {
  CalendarOutlined,
  PlusOutlined,
  SearchOutlined,
  ReloadOutlined,
  TeamOutlined,
  UserOutlined,
  EditOutlined,
  LockOutlined,
} from "@ant-design/icons";
import { readStoredUser } from "@/utils/auth";
import { eventSignupPeriod, signupWindow } from "@/utils/eventSignup";
import SiteHeader from "../components/SiteHeader";
import { teamApi, teamError } from "@/lib/besti";
import { SeasonLineups, useSeasonArchive } from "./SeasonArchive";
import { CampList, campRosters, type RosterSeat } from "./CampList";
import SelectionPanel from "./SelectionPanel";
import { categories, lineupNames, plannerUrl, seasonLabel, type Kind } from "./teams";
import "./planner.css";

type Person = { id: number; name: string; captain: boolean };
type Team = {
  id: number;
  version: number;
  kind: Kind;
  name: string;
  english: string;
  captain: number | null;
  captain_name: string;
  first_id: number | null;
  first_name: string;
  second_id: number | null;
  second_name: string;
  note: string;
  recruiting: boolean;
  series_rank?: number | null;
  training?: {sessions: number; pending: number; played: number; offsets: number};
};
type Round = {
  id: number;
  version: number;
  kind: Kind;
  label: string;
  starts: string | null;
  ends: string | null;
  practice: boolean;
  invitational: boolean;
  seats: number | null;
  event_id: number | null;
  deadline: string | null;
  contest_id: number | null;
  contest_time: string | null;
  synced_at: string | null;
  published: boolean | null;
};
type Mark = {
  automatic: boolean;
  round_id: number;
  team_id: number | null;
  personal_id: number | null;
  state: string;
  ranking: number | null;
  award: string;
  note: string;
  practice_name: string;
  trained_at?: string;
  verified: boolean;
  substitute: boolean;
  played: boolean;
  quota_source: string | null;
  quota_owner: string | null;
  quota_conditions: string | null;
  lineup?: string;
  image_id: string | null;
  version: number;
};
type Board = {
  me: number;
  manager: boolean;
  people: Person[];
  teams: Team[];
  rounds: Round[];
  entries: Mark[];
  seasons: number[];
  schedule: {
    roster: RosterSeat[];
    archiveYears: number[];
    upcoming: { season: number; kind: Kind; id: number }[];
  };
  signups: { event_id: number; user_id: number; status: string }[];
  events: { event_id: number; name: string; signup_start: string; signup_end: string | null; max_signup: number | null }[];
};
type Dialog =
  | { type: "team"; team?: Team }
  | { type: "round"; practice?: boolean; round?: Round }
  | {
      type: "entry";
      round: Round;
      mark?: Mark;
      team?: Team;
      person?: Person;
      edit: boolean;
    };
const states: Record<string, string> = {
  applied: "申请中",
  quota: "已有名额",
  signed: "已报名",
  wildcard: "申请外卡",
  star: "打星",
  skip: "不参加",
  attended: "已参加",
  absent: "缺席",
  official: "有正式比赛",
};
const medals: Record<string, string> = {
  Au: "金牌",
  Ag: "银牌",
  Cu: "铜牌",
  Fe: "优胜奖",
};
const teamStates = [
  "applied",
  "signed",
  "wildcard",
  "star",
  "skip",
  "attended",
];
const regionalStates = ["quota", ...teamStates];
const ranked = (state: string) =>
  ["signed", "star", "attended"].includes(state);
const eventUrl = (id: number) => "/contest/signup/" + id;

function WinterSignupAction({ id, event, status, eligible, count }: {
  id: number;
  event?: Board["events"][number];
  status?: string;
  eligible: boolean;
  count: number;
}) {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!eligible || status || !event) return;
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [eligible, status, event]);
  const blocked = !event?.signup_start ? "暂未开放报名" : !eligible ? "仅限现役校队成员报名" :
    signupWindow({ signupStart: event.signup_start, signupEnd: event.signup_end, signupCount: count, maxSignup: event.max_signup }, now);
  const action = status === "approved" ? "查看我的报名" : status === "pending" ? "查看报名进度" : blocked ? "查看赛事" : "前往报名";
  return <div className="tp-signup-link">
    {!status && blocked && <span>{blocked}</span>}
    <Link href={eventUrl(id)}>{action} →</Link>
  </div>;
}
const imageUrl = (id: string) => "/api/team-space/planner/images/" + id;
const member = (t: Team, id: number) =>
  [t.captain, t.first_id, t.second_id].includes(id);
const dateText = (r: Round) =>
  r.starts
    ? r.starts.slice(5).replace("-", ".") +
      (r.ends && r.ends !== r.starts
        ? " – " + r.ends.slice(5).replace("-", ".")
        : "")
    : "日期待定";
const stateLabel = (state: string, vp: boolean) =>
  vp && state === "skip" ? "未参加" : states[state];
const statusText = (mark: Mark, vp: boolean) =>
  [
    mark.practice_name,
    stateLabel(mark.state, vp),
    mark.ranking ? "第 " + mark.ranking + " 名" : "",
    medals[mark.award],
    mark.note,
    mark.quota_source && "名额来源 " + mark.quota_source,
    mark.quota_owner && "分配权归属 " + mark.quota_owner,
    mark.quota_conditions,
    mark.automatic ? (vp ? "来自赛事报名" : "来自牛客总榜") : "",
  ]
    .filter(Boolean)
    .join(" · ");

function RegistrationCell({
  row,
  edit,
  open,
  vp = false,
}: {
  row?: Mark;
  vp?: boolean;
  edit: boolean;
  open: () => void;
}) {
  return (
    <td className="tp-mark">
      <button
        type="button"
        disabled={!edit && !row}
        onClick={open}
        title={row ? statusText(row, vp) : edit ? "点击登记" : "未登记"}
        aria-label={row ? statusText(row, vp) : edit ? "登记" : "未登记"}
      >
        {row ? (
          <>
            {row.practice_name && <small>{row.practice_name}</small>}
            <span
              className={
                "tp-status is-" +
                row.state +
                (!vp && row.award ? " award-" + row.award : "")
              }
            >
              {row.state === "star" && "★ "}
              {(!vp && medals[row.award]) || stateLabel(row.state, vp)}
              {!vp && row.ranking && " #" + row.ranking}
            </span>
            {vp && (row.award || row.ranking) && (
              <small>
                {medals[row.award]}
                {row.ranking && " #" + row.ranking}
              </small>
            )}
            {vp && row.state === "attended" && (
              <small>{row.verified ? "已核验" : "待核验"}</small>
            )}
            {!vp && row.substitute && <small>已批准折抵 VP</small>}
            {!vp && row.state === "star" && row.played && <small>已出赛</small>}
            {row.quota_source && <small>{row.quota_source} · {row.quota_owner}</small>}
            {row.note && <small>{row.note}</small>}
          </>
        ) : (
          <span className="tp-blank">{edit ? "+" : "—"}</span>
        )}
      </button>
      {row?.image_id && (
        <div className="tp-proof">
          <AntImage
            src={imageUrl(row.image_id)}
            alt={(row.practice_name || "参赛记录") + " 截图"}
            width={110}
            height={54}
            style={{ objectFit: "contain" }}
          />
        </div>
      )}
    </td>
  );
}

export default function Planner() {
  const [board, setBoard] = useState<Board & { season: number }>();
  const archive = useSeasonArchive(board?.me);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [kind, setKind] = useState<Kind>("winter");
  const [season, setSeason] = useState(2026);
  const [vp, setVp] = useState(false);
  const [selection, setSelection] = useState(false);
  const [includePast, setIncludePast] = useState(false);
  const [mine, setMine] = useState(false);
  const [keyword, setKeyword] = useState("");
  const [dialog, setDialog] = useState<Dialog>();
  const [saving, setSaving] = useState(false);
  const [api, holder] = message.useMessage();
  const firstLoad = useRef(true);
  const generation = useRef({seq: 0});
  const scroller = useRef<HTMLDivElement>(null);
  const refresh = useCallback(async () => {
    const key = ++generation.current.seq;
    setLoading(true);
    try {
      const b = await teamApi<Board>("/planner?season=" + season);
      if (key === generation.current.seq) {
        const latest = b.seasons[0];
        if (latest && season > latest) {
          const url = new URL(window.location.href);
          url.searchParams.set("season", String(latest));
          window.history.replaceState(null, "", url);
          setSeason(latest);
          return;
        }
        if (firstLoad.current) {
          const params = new URLSearchParams(window.location.search);
          const hasSeason =
            Number.isInteger(Number(params.get("season"))) &&
            Number(params.get("season")) >= 2000 &&
            Number(params.get("season")) <= 2100;
          const selected = params.get("tab") as Kind;
          const hasTab = Object.hasOwn(categories, selected);
          if (hasTab) setKind(selected);
          setMine(params.get("mine") === "1");
          setVp((selected === "invite" || selected === "regional") && params.get("view") === "vp");
          setSelection(selected === "invite" && params.get("view") === "selection");
          const next = b.schedule.upcoming.find(
            (r) =>
              (!hasSeason || r.season === season) &&
              (!hasTab || r.kind === selected),
          );
          const initial = hasSeason
            ? Number(params.get("season"))
            : (next?.season ??
              b.schedule.upcoming[0]?.season ??
              b.seasons[0] ??
              season);
          if (!hasTab && next) setKind(next.kind);
          firstLoad.current = false;
          if (initial !== season) {
            setSeason(initial);
            return;
          }
        }
        setBoard({ ...b, season });
        setError("");
      }
    } catch (e) {
      if (key === generation.current.seq) {
        setError(teamError(e));
        setBoard(undefined);
        setDialog(undefined);
      }
    } finally {
      if (key === generation.current.seq) setLoading(false);
    }
  }, [season]);
  useEffect(() => {
    const requests = generation.current;
    let previous = readStoredUser()?.userId;
    // A season switch, auth event or unmount can supersede this initial read.
    const initial = requests.seq;
    queueMicrotask(() => { if (requests.seq === initial) void refresh(); });
    const reset = () => {
      const userId = readStoredUser()?.userId;
      // A 401 also fires this event. Never fetch again on logout.
      if (!userId) {
        previous = undefined;
        requests.seq++;
        setBoard(undefined);
        setDialog(undefined);
        setLoading(false);
        setError("请登录校队成员账号后查看组队与报名。");
        return;
      }
      // Session heartbeats should not interrupt an in-progress edit.
      if (userId !== previous) {
        setBoard(undefined);
        setDialog(undefined);
        previous = userId;
      }
      void refresh();
    };
    const onStorage = (e: StorageEvent) => {
      if (e.key === "user_info" || e.key === null) reset();
    };
    window.addEventListener("storage", onStorage);
    window.addEventListener("auth-state-change", reset);
    return () => {
      requests.seq++;
      window.removeEventListener("storage", onStorage);
      window.removeEventListener("auth-state-change", reset);
    };
  }, [refresh]);
  function navigate(k: Kind, y: number, practice = false, scores = false) {
    if (y !== season) {
      generation.current.seq++;
      setDialog(undefined);
      setLoading(true);
      setSeason(y);
    }
    scroller.current?.scrollTo(0, 0);
    setKind(k);
    setVp(practice);
    setSelection(scores);
    if (k !== kind || y !== season) {
      setIncludePast(false);
      setKeyword("");
      setMine(false);
    }
    window.history.replaceState(
      null,
      "",
      plannerUrl(y, k, mine && k === kind && y === season, scores ? "selection" : practice ? "vp" : undefined),
    );
  }
  async function save(path: string, data?: unknown, method = "POST") {
    if (saving) return;
    setSaving(true);
    try {
      await teamApi("/planner" + path, method, data);
      setDialog(undefined);
      api.success("已更新");
      await refresh();
    } catch (e) {
      api.error(teamError(e));
    } finally {
      setSaving(false);
    }
  }
  const winter = kind === "winter";
  const b = board?.season === season ? board : undefined;
  const newest = b?.seasons[0] ?? 2026;
  const pastSeason = season < newest && !b?.seasons.includes(season);
  const previousTeams = archive.rows.filter((t) => t.year === season);
  const summer = kind === "summer";
  const all = b?.rounds.filter((r) => r.kind === kind) || [];
  const hasPractice = kind === "invite" || kind === "regional";
  const showScores = kind === "invite" && selection;
  const showPractice = hasPractice && vp;
  const entriesForKind =
    b?.schedule.roster.filter((r) => r.kind === kind) ?? [];
  const campArchive =
    (winter || summer) &&
    (pastSeason || (!all.length && entriesForKind.length > 0));
  const historic = pastSeason || campArchive;
  const pending =
    b?.schedule.upcoming.filter(
      (r) => r.season === season && r.kind === kind,
    ) ?? [];
  const pendingIds = new Set(pending.map((r) => r.id));
  const defaultRounds = all.filter((r) => r.practice === showPractice);
  const hasFinished =
    kind === "regional" && !showPractice &&
    pendingIds.size > 0 &&
    defaultRounds.some((r) => !pendingIds.has(r.id));
  const rounds =
    hasFinished && !includePast
      ? defaultRounds.filter((r) => pendingIds.has(r.id))
      : defaultRounds;
  const nextWinter = b?.schedule.upcoming.find(
    (r) => r.kind === "winter" && r.season > season,
  );
  const events = [
    ...new Set(
      rounds.map((r) => r.event_id).filter((id): id is number => id !== null),
    ),
  ];
  const teams = b?.teams.filter((t) => t.kind === kind) || [];
  const current = b?.me || 0;
  const eligible = !historic && b?.people.some((p) => p.id === current);
  const assigned = teams.some((t) => member(t, current));
  const manager = !historic && !!b?.manager;
  const canEdit = (t: Team) => manager || t.captain === current;
  const query = keyword.toLowerCase().trim();
  const match = (...s: string[]) => s.join(" ").toLowerCase().includes(query);
  const camps = campRosters(entriesForKind, kind, mine, query);
  const past = previousTeams.filter(
    (t) =>
      t.kind === kind &&
      (!mine || t.mine) &&
      match(t.team, ...t.members, t.event),
  );
  const shownTeams = teams.filter(
    (t) =>
      (!mine || member(t, current)) &&
      match(
        t.name,
        t.english,
        t.captain_name,
        t.first_name,
        t.second_name,
        t.note,
      ),
  );
  const signup = (id: number, e: number | null) =>
    b?.signups.find((x) => x.user_id === id && x.event_id === e)?.status;
  const confirmed = (id: number) =>
    events.some((e) => signup(id, e) === "approved");
  const people =
    b?.people.filter((p) => (!mine || p.id === current) && match(p.name)) || [];
  const marks = new Map(
    b?.entries.map((m) => [m.round_id + "-" + (m.team_id ?? m.personal_id), m]),
  );
  const lookup = (r: Round, id: number) => marks.get(r.id + "-" + id);
  const years = [
    ...new Set([
      ...(b?.seasons || []),
      ...(b?.schedule.archiveYears || []),
      season,
      ...archive.rows.map((t) => t.year).filter((y) => y < newest),
    ]),
  ].sort((a, z) => z - a);
  function changeSeason(y: number) {
    const next = b?.schedule.upcoming.find((r) => r.season === y);
    const target =
      !vp && !selection &&
      next &&
      y > season &&
      !b?.schedule.upcoming.some((r) => r.season === y && r.kind === kind) &&
      y === newest &&
      next.kind === "winter"
        ? "winter"
        : kind;
    navigate(target, y, vp && (target === "invite" || target === "regional"), selection && target === "invite");
  }
  const showNote =
    !winter && !showPractice && shownTeams.some((t) => t.note?.trim());
  const rankedSeries = summer && teams.some((t) => t.series_rank);
  if (rankedSeries)
    shownTeams.sort(
      (x, y) => (x.series_rank ?? Infinity) - (y.series_rank ?? Infinity),
    );
  const proofs = showPractice
    ? shownTeams.reduce(
        (total, t) =>
          total + rounds.filter((r) => lookup(r, t.id)?.image_id).length,
        0,
      )
    : 0;
  const visible = winter ? people.length : shownTeams.length;
  const stats = campArchive
    ? camps.length + (winter ? " 人" : " 支队伍")
    : historic
      ? archive.loading || archive.failed
        ? ""
        : past.length + " 条参赛记录"
      : showPractice
        ? proofs + " 张截图"
        : winter
          ? (b?.people.filter((p) => confirmed(p.id)).length || 0) +
            " / " +
            (b?.people.length || 0) +
            " 人已报名"
          : teams.length +
            " 支队伍 · " +
            teams.filter((t) => t.recruiting).length +
            " 支招募中";
  return (
    <>
      <SiteHeader />
      {holder}
      <main className="content-page-shell tp">
        <div className="tp-heading">
          <div>
            <div className="tp-kicker">
              <LockOutlined /> 校队内部
            </div>
            <h1>组队与报名</h1>
          </div>
          {b && (
            <div className="tp-controls">
              <label htmlFor="tp-season" className="tp-season-label">
                赛季
              </label>
              <Select
                id="tp-season"
                aria-label="赛季"
                value={season}
                showSearch={{ optionFilterProp: "label" }}
                style={{ width: 186 }}
                onChange={changeSeason}
                options={years.map((y) => ({
                  value: y,
                  label: seasonLabel(y),
                }))}
              />
              <Button
                aria-label="刷新"
                title="刷新"
                icon={<ReloadOutlined />}
                loading={loading}
                onClick={() => {
                  if (historic || archive.failed) archive.retry();
                  void refresh();
                }}
              />
            </div>
          )}
        </div>
        {error && (
          <Alert
            type="info"
            showIcon
            title={error}
            description={
              <div className="tp-controls">
                <Link href="/login">登录账号</Link>
                <Link href="/join-team">申请入队</Link>
                <Button size="small" onClick={refresh}>
                  重试
                </Button>
              </div>
            }
          />
        )}
        {!b && loading && (
          <div className="tp-loading">
            <Spin size="large" />
          </div>
        )}
        {b && (
          <section className="tp-card">
            <nav aria-label="比赛类别" className="tp-tabs">
              {(Object.keys(categories) as Kind[]).map((k) => (
                <button
                  type="button"
                  key={k}
                  aria-pressed={kind === k}
                  onClick={() => navigate(k, season)}
                >
                  {k === "winter" ? <UserOutlined /> : <TeamOutlined />}
                  {categories[k]}{" "}
                  <small>{k === "winter" ? "单人" : "多人"}</small>
                </button>
              ))}
            </nav>
            <div className="tp-toolbar">
              <div className="tp-summary">
                <h2>{categories[kind]}</h2>
                <span>{stats}</span>
                {campArchive && entriesForKind.length > 0 && (
                  <a
                    className="tp-series-link"
                    target="_blank"
                    rel="noreferrer"
                    href={
                      winter && season === 2026
                        ? "https://ac.nowcoder.com/acm/contest/series-rank/index?seriesKey=26winter"
                        : "https://ac.nowcoder.com/acm/contest/" +
                          entriesForKind[0].source_contest +
                          "#rank"
                    }
                  >
                    牛客榜单 ↗
                  </a>
                )}
                {campArchive && winter && nextWinter && (
                  <Button
                    size="small"
                    onClick={() => navigate("winter", nextWinter.season)}
                  >
                    {nextWinter.season} 牛客寒假报名 →
                  </Button>
                )}
                {summer && season === 2026 && (
                  <a
                    className="tp-series-link"
                    href="https://ac.nowcoder.com/acm/contest/series-rank/index?seriesKey=26summer"
                    target="_blank"
                    rel="noreferrer"
                  >
                    牛客总榜 ↗
                  </a>
                )}
              </div>
              <div className="tp-controls">
                <Input
                  aria-label="搜索"
                  placeholder={
                    campArchive
                      ? winter
                        ? "搜索姓名或昵称"
                        : "搜索队名或队员"
                      : historic
                        ? "搜索队伍、队员或比赛"
                        : winter
                          ? "搜索姓名"
                          : "搜索队名或队员"
                  }
                  prefix={<SearchOutlined />}
                  allowClear
                  className="tp-search"
                  value={keyword}
                  onChange={(e) => setKeyword(e.target.value)}
                />
                <Checkbox
                  checked={mine}
                  onChange={(e) => {
                    setMine(e.target.checked);
                    window.history.replaceState(null, "", plannerUrl(season, kind, e.target.checked,
                      showScores ? "selection" : showPractice ? "vp" : undefined));
                  }}
                >
                  只看我的
                </Checkbox>
                {manager && !showScores && (
                  <Button
                    icon={<CalendarOutlined />}
                    onClick={() =>
                      setDialog({ type: "round", practice: showPractice })
                    }
                  >
                    添加场次
                  </Button>
                )}
                {!winter && !showScores && (manager || (eligible && !assigned)) && (
                  <Button
                    type="primary"
                    icon={<PlusOutlined />}
                    onClick={() => setDialog({ type: "team" })}
                  >
                    创建队伍
                  </Button>
                )}
              </div>
            </div>
            {campArchive ? (
              <CampList
                rows={camps}
                winter={winter}
                filtered={mine || !!query}
              />
            ) : historic ? (
              archive.loading ? (
                <div className="tp-loading">
                  <Spin />
                </div>
              ) : archive.failed ? (
                <Alert
                  type="warning"
                  title="历史赛季加载失败"
                  action={
                    <Button size="small" onClick={archive.retry}>
                      重试
                    </Button>
                  }
                />
              ) : (
                <>
                  <div className="tp-help">
                    历史阵容 · 按校队参赛记录展示，仅供查阅
                  </div>
                  <SeasonLineups rows={past} filtered={mine || !!query} />
                </>
              )
            ) : (
              <>
                {hasFinished && (
                  <div className="tp-plan-next">
                    <div className="tp-switch">
                      <button
                        type="button"
                        aria-pressed={!includePast}
                        onClick={() => {
                          setIncludePast(false);
                          scroller.current?.scrollTo(0, 0);
                        }}
                      >
                        剩余场次（{pendingIds.size}）
                      </button>
                      <button
                        type="button"
                        aria-pressed={includePast}
                        onClick={() => {
                          setIncludePast(true);
                          scroller.current?.scrollTo(0, 0);
                        }}
                      >
                        全部场次（{defaultRounds.length}）
                      </button>
                    </div>
                  </div>
                )}
                {winter &&
                  events.map((id) => {
                    const status = signup(current, id);
                    const event = b.events.find((e) => e.event_id === id);
                    const source = rounds.find(
                      (r) => r.event_id === id && r.contest_id,
                    );
                    return (
                      <div className="tp-event" key={id}>
                        <div>
                          <strong>
                            {event?.name || "牛客寒假集训营"}
                          </strong>
                          {event?.signup_start && <span>
                            {eventSignupPeriod(event.signup_start, event.signup_end)} · 北京时间
                          </span>}
                          {source && (
                            <a
                              className="tp-source"
                              href={
                                "https://ac.nowcoder.com/acm/contest/series-rank/index?seriesKey=" +
                                String(season).slice(-2) +
                                "winter"
                              }
                              rel="noopener noreferrer"
                              target="_blank"
                              title={
                                "按报名 UID 同步出勤 · 最近检查 " +
                                source.synced_at
                              }
                            >
                              牛客总榜 ↗
                            </a>
                          )}
                        </div>
                        <WinterSignupAction id={id} event={event} status={status} eligible={!!eligible}
                          count={b.signups.filter((s) => s.event_id === id && s.status === "approved").length} />
                      </div>
                    );
                  })}
                {!winter && (
                  <div className="tp-help">
                    {hasPractice && (
                      <div className="tp-switch">
                        <button
                          type="button"
                          aria-pressed={!showPractice && !showScores}
                          onClick={() => navigate(kind, season, false)}
                        >
                          赛事报名
                        </button>
                        <button
                          type="button"
                          aria-pressed={showPractice}
                          onClick={() => navigate(kind, season, true)}
                        >
                          VP 训练
                        </button>
                        {kind === "invite" && (
                          <button type="button" aria-pressed={showScores}
                            onClick={() => navigate("invite", season, false, true)}>
                            选站积分
                          </button>
                        )}
                      </div>
                    )}
                    <span>
                      {showScores ? null : showPractice
                        ? "每周自选时间全员合练。每阶段首站前至少 3 场，每增一站再加 1 场。同一套题只算一次。"
                        : rankedSeries
                          ? "各场仅列牛客总榜记录的名次，赛后 VP 见多校备注。"
                          : kind === "invite"
                            ? "每人限一队。寒假实到至少 4 场或经批准补齐。正式出赛后请登记「已参加」。"
                            : kind === "regional"
                              ? "区域赛按一队、二队、三队依次选站。名额分配权不改变顺位。"
                              : "每类比赛每人限一队，每队最多三人。正式报名请按主办方要求办理。"}
                    </span>
                  </div>
                )}
                {showScores ? (
                  <SelectionPanel key={season + "-" + b.me} {...{season,manager,query,mine,me:b.me}} refreshToken={b} />
                ) : (
                <div
                  className="tp-scroll"
                  tabIndex={0}
                  aria-label="组队与报名明细，可横向滚动"
                  ref={scroller}
                >
                  <AntImage.PreviewGroup>
                    <table className={winter ? "tp-personal" : "tp-group"}>
                      <thead>
                        <tr>
                          {winter ? (
                            <>
                              <th className="tp-pin">队员</th>
                              <th>报名状态</th>
                              <th>参与场次</th>
                            </>
                          ) : (
                            <>
                              <th className="tp-pin">队伍</th>
                              <th>队长</th>
                              <th>队员一</th>
                              <th>队员二</th>
                              {showNote && (
                                <th>{summer ? "多校备注" : "备注"}</th>
                              )}
                              {rankedSeries && <th>总排名</th>}
                            </>
                          )}
                          {rounds.map((r) => (
                            <th
                              key={r.id}
                              className={
                                r.practice
                                  ? "tp-vp"
                                  : hasFinished && pendingIds.has(r.id)
                                    ? "tp-next"
                                    : ""
                              }
                            >
                              <button
                                type="button"
                                disabled={!manager}
                                title={manager ? "编辑场次" : r.label}
                                onClick={() =>
                                  setDialog({ type: "round", round: r })
                                }
                              >
                                <span>
                                  {r.practice ? "VP · " : ""}
                                  {r.label} {manager && <EditOutlined />}
                                </span>
                                <small>
                                  {r.starts &&
                                  !r.starts.startsWith(String(season))
                                    ? r.starts.slice(0, 4) + "."
                                    : ""}
                                  {dateText(r)}
                                </small>
                              </button>
                              {r.seats != null && <small>{r.seats} 个名额</small>}
                              {r.contest_id && (
                                <a
                                  className="tp-time"
                                  href={
                                    "https://ac.nowcoder.com/acm/contest/" +
                                    r.contest_id
                                  }
                                  target="_blank"
                                  rel="noopener noreferrer"
                                  aria-label={
                                    r.label + " 牛客赛程 " + r.contest_time
                                  }
                                  title={
                                    r.published
                                      ? "已出榜 · 自动同步出勤"
                                      : "赛后按牛客总榜同步出勤"
                                  }
                                >
                                  {r.contest_time} ↗
                                </a>
                              )}
                            </th>
                          ))}
                        </tr>
                      </thead>
                      <tbody>
                        {winter
                          ? people.map((p) => {
                              const n = rounds.filter(
                                (r) => lookup(r, p.id)?.state === "attended",
                              ).length;
                              return (
                                <tr
                                  key={p.id}
                                  className={p.id === current ? "tp-self" : ""}
                                >
                                  <th scope="row" className="tp-pin">
                                    {p.name}{" "}
                                    {p.id === current && (
                                      <Tag color="blue">我</Tag>
                                    )}
                                  </th>
                                  <td>
                                    {events.length
                                      ? events.map((e) => (
                                          <div key={e}>
                                            {events.length > 1 && (
                                              <small>
                                                {
                                                  b.events.find(
                                                    (v) => v.event_id === e,
                                                  )?.name
                                                }
                                              </small>
                                            )}
                                            {signup(p.id, e) === "approved" ? (
                                              <span className="tp-status is-signed">
                                                已报名
                                              </span>
                                            ) : signup(p.id, e) ===
                                              "pending" ? (
                                              "待审核"
                                            ) : (
                                              "未报名"
                                            )}
                                          </div>
                                        ))
                                      : "—"}
                                  </td>
                                  <td>
                                    <b>{n}</b>{" "}
                                    <span className="tp-muted">
                                      / {rounds.length}
                                    </span>
                                  </td>
                                  {rounds.map((r) => {
                                    const mark = lookup(r, p.id);
                                    const edit =
                                      manager &&
                                      (signup(p.id, r.event_id) ===
                                        "approved" ||
                                        !!mark);
                                    return (
                                      <RegistrationCell
                                        key={r.id}
                                        row={mark}
                                        edit={edit}
                                        open={() =>
                                          setDialog({
                                            type: "entry",
                                            round: r,
                                            person: p,
                                            mark,
                                            edit,
                                          })
                                        }
                                      />
                                    );
                                  })}
                                </tr>
                              );
                            })
                          : shownTeams.map((t) => {
                              const edit = canEdit(t);
                              return (
                                <tr
                                  key={t.id}
                                  className={
                                    member(t, current) ? "tp-self" : ""
                                  }
                                >
                                  <th scope="row" className="tp-pin">
                                    <div className="tp-name">{t.name}</div>
                                    {t.english && t.english !== t.name && (
                                      <small className="tp-english">
                                        {t.english}
                                      </small>
                                    )}
                                    <small className="tp-lineup">
                                      {lineupNames(t)}
                                    </small>
                                    {showPractice && t.training && (
                                      <small className="tp-vp-progress">
                                        已核 {t.training.sessions} 场{t.training.offsets > 0 && " · 折抵 " + t.training.offsets + " 场"}
                                        <br />下一站累计需 {3+t.training.played} 场
                                      </small>
                                    )}
                                    <div className="tp-actions">
                                      {t.recruiting && (
                                        <span className="tp-open">招募中</span>
                                      )}
                                      {edit && (
                                        <button
                                          onClick={() =>
                                            setDialog({ type: "team", team: t })
                                          }
                                        >
                                          编辑队伍
                                        </button>
                                      )}
                                      {t.recruiting &&
                                        eligible &&
                                        !assigned && (
                                          <Popconfirm
                                            title="确定加入这支队伍？"
                                            onConfirm={() =>
                                              save(
                                                "/teams/" +
                                                  t.id +
                                                  "/enter?version=" +
                                                  t.version,
                                              )
                                            }
                                          >
                                            <button>加入</button>
                                          </Popconfirm>
                                        )}
                                      {member(t, current) &&
                                        (kind !== "invite" || !t.first_id || !t.second_id || manager) &&
                                        t.captain !== current && (
                                          <Popconfirm
                                            title="确定退出这支队伍？"
                                            onConfirm={() =>
                                              save(
                                                "/teams/" +
                                                  t.id +
                                                  "/leave?version=" +
                                                  t.version,
                                              )
                                            }
                                          >
                                            <button>退出</button>
                                          </Popconfirm>
                                        )}
                                    </div>
                                  </th>
                                  <td>{t.captain_name}</td>
                                  <td>{t.first_name || "—"}</td>
                                  <td>{t.second_name || "—"}</td>
                                  {showNote && (
                                    <td className="tp-note">{t.note || "—"}</td>
                                  )}
                                  {rankedSeries && (
                                    <td className="tp-series-place">
                                      {t.series_rank
                                        ? "#" + t.series_rank
                                        : "—"}
                                    </td>
                                  )}
                                  {rounds.map((r) => {
                                    const mark = lookup(r, t.id);
                                    return (
                                      <RegistrationCell
                                        key={r.id}
                                        row={mark}
                                        edit={edit && (manager || !(mark?.verified || mark?.substitute || mark?.quota_source))}
                                        vp={r.practice}
                                        open={() =>
                                          setDialog({
                                            type: "entry",
                                            round: r,
                                            team: t,
                                            mark,
                                            edit: edit && (manager || !(mark?.verified || mark?.substitute || mark?.quota_source)),
                                          })
                                        }
                                      />
                                    );
                                  })}
                                </tr>
                              );
                            })}
                      </tbody>
                    </table>
                  </AntImage.PreviewGroup>
                </div>
                )}
                {!showScores && !visible && (
                  <Empty
                    className="tp-empty"
                    image={Empty.PRESENTED_IMAGE_SIMPLE}
                    description={
                      mine || keyword
                        ? "没有符合条件的记录"
                        : winter
                          ? "暂无在队成员"
                          : "还没有队伍，可以创建本赛季的第一支队伍"
                    }
                  />
                )}
              </>
            )}
          </section>
        )}
        {b && dialog && (
          <Editor
            {...{ b, kind, season, dialog, saving, save }}
            close={() => setDialog(undefined)}
          />
        )}
      </main>
    </>
  );
}

function Editor({
  b,
  kind,
  season,
  dialog,
  saving,
  close,
  save,
}: {
  b: Board;
  kind: Kind;
  season: number;
  dialog: Dialog;
  saving: boolean;
  close: () => void;
  save: (path: string, data?: unknown, method?: string) => Promise<void>;
}) {
  const team = dialog.type === "team" ? dialog.team : undefined;
  const r = dialog.type === "round" ? dialog.round : undefined;
  const m = dialog.type === "entry" ? dialog.mark : undefined;
  const winter = kind === "winter";
  const [captain, setCaptain] = useState(
    team ? team.captain : b.people.some((p) => p.id === b.me) ? b.me : null,
  );
  const [one, setOne] = useState(team?.first_id ?? null),
    [two, setTwo] = useState(team?.second_id ?? null);
  const [open, setOpen] = useState(team?.recruiting ?? true);
  const [eventId, setEvent] = useState(
    r?.event_id ?? b.events[0]?.event_id ?? null,
  );
  const [practice, setPractice] = useState(
    r?.practice ?? (dialog.type === "round" && !!dialog.practice),
  );
  const isVp = dialog.type === "entry" && dialog.round.practice;
  const [state, setState] = useState(
    m?.state || (winter || isVp ? "attended" : "applied"),
  );
  const canRank = !winter && (isVp ? state === "attended" : ranked(state));
  const [rank, setRank] = useState<number | null>(m?.ranking || null);
  const [award, setAward] = useState(m?.award || "");
  const [remove, setRemove] = useState(false);
  const [verified, setVerified] = useState(m?.verified ?? false);
  const [played, setPlayed] = useState(m?.played ?? false);
  const [offset, setOffset] = useState(m?.substitute ?? false);
  const [invite, setInvite] = useState(r?.invitational ?? true);
  const stage = kind === "invite" || kind === "regional";
  const actual = state === "attended" || (state === "star" && (played || !!rank));
  const [file, setFile] = useState<File>();
  const [warning, setWarning] = useState("");
  const readonly = dialog.type === "entry" && !dialog.edit;
  const caption =
    dialog.type === "entry"
      ? dialog.round.label + " · " + (dialog.team?.name || dialog.person?.name)
      : "";
  const title =
    dialog.type === "team"
      ? team
        ? "编辑队伍"
        : "创建队伍"
      : dialog.type === "round"
        ? r
          ? "编辑场次"
          : "添加场次"
        : caption;
  const available = b.people.map((p) => ({
    value: p.id,
    label: p.name,
    disabled: b.teams.some(
      (t) => t.kind === kind && t.id !== team?.id && member(t, p.id),
    ),
  }));
  function personSelect(
    label: string,
    v: number | null,
    change: (n: number | null) => void,
    old?: string,
    lead = false,
  ) {
    const missing =
      !!old && (v === null || !available.some((o) => o.value === v));
    return (
      <label>
        {label}
        <Select
          aria-label={label}
          placeholder={
            missing ? old + "（历史记录）" : lead ? "请选择" : "暂空"
          }
          value={v ?? undefined}
          allowClear={!lead}
          disabled={(lead && !team && !b.manager) ||
            (kind === "invite" && !b.manager && !!team?.first_id && !!team?.second_id)}
          onChange={(n) => change(n ?? null)}
          options={[
            ...available.map((option) => ({
              ...option,
              disabled: option.disabled || (option.value !== v && [captain, one, two].includes(option.value)),
            })),
            ...(missing && v ? [{ value: v, label: old }] : []),
          ]}
          showSearch={{ optionFilterProp: "label" }}
        />
      </label>
    );
  }
  async function submit(form?: FormData) {
    const field = (k: string) => String(form?.get(k) || "").trim();
    if (dialog.type === "team") {
      if (!field("name")) return setWarning("请填写队名");
      if (captain === null && !team?.captain_name)
        return setWarning("请选择队长");
      return save("/teams", {
        season,
        kind,
        id: team?.id,
        version: team?.version || 0,
        name: field("name"),
        english: field("english"),
        captain,
        first: one,
        second: two,
        recruiting: open,
        note: field("note"),
      });
    }
    if (dialog.type === "round") {
      if (!field("label")) return setWarning("请填写场次名称");
      if (winter && !eventId) return setWarning("请先发布牛客寒假个人报名赛事");
      return save("/rounds", {
        season,
        kind,
        id: r?.id,
        version: r?.version || 0,
        label: field("label"),
        starts: field("starts") || null,
        ends: practice ? null : field("ends") || null,
        practice,
        eventId: winter ? eventId : null,
        invitational: invite,
        seats: kind==="invite" && !practice && invite && field("seats") ? Number(field("seats")) : null,
      });
    }
    if (form && isVp && canRank && (!field("practice") || !field("trainedAt")))
      return setWarning("请填训练时间和赛题来源");
    const payload = {
      roundId: dialog.round.id,
      teamId: dialog.team?.id,
      personalId: dialog.person?.id,
      version: m?.version || 0,
      state: form ? state : "",
      ranking: form && canRank ? rank : null,
      award: form && canRank ? award : "",
      practiceName: field("practice"),
      note: field("note"),
      removeImage: remove,
      trainedAt: form && isVp && canRank && field("trainedAt") ? field("trainedAt") + ":00" : null,
      verified: !!form && b.manager && isVp && canRank && verified,
      played: !!form && stage && !isVp && actual,
      substitute: !!form && b.manager && stage && !isVp && actual && offset,
      ...(form && b.manager && kind==="regional" && !isVp && ["quota","signed","star","attended"].includes(state)
        ? {quotaSource: field("quotaSource"), quotaOwner: field("quotaOwner"), quotaConditions: field("quotaConditions")}
        : {}),
    };
    const data = new FormData();
    data.append(
      "payload",
      new Blob([JSON.stringify(payload)], { type: "application/json" }),
    );
    if (file && form) data.append("image", file);
    return save("/entries", data);
  }
  const target = team || r;
  const canRemove = (target && !(team && kind === "invite" && team.first_id && team.second_id && !b.manager)) ||
    (!!m && !m.automatic && !readonly);
  return (
    <Modal
      open
      width={540}
      title={title}
      onCancel={close}
      footer={null}
      mask={{ closable: !saving }}
    >
      <form
        className="tp-form"
        onSubmit={(e) => {
          e.preventDefault();
          void submit(new FormData(e.currentTarget));
        }}
      >
        {dialog.type === "team" && (
          <>
            <label>
              队名
              <Input
                name="name"
                required
                maxLength={90}
                defaultValue={team?.name}
                placeholder="请输入中文队名"
              />
            </label>
            <label>
              英文队名
              <Input
                name="english"
                maxLength={120}
                defaultValue={team?.english}
                placeholder="选填"
              />
            </label>
            <div className="tp-fields">
              {personSelect(
                "队长",
                captain,
                setCaptain,
                team?.captain_name,
                true,
              )}
              {personSelect("队员一", one, setOne, team?.first_name)}
              {personSelect("队员二", two, setTwo, team?.second_name)}
            </div>
            <Checkbox
              checked={!!open && (!one || !two)}
              disabled={!!one && !!two}
              onChange={(e) => setOpen(e.target.checked)}
            >
              开放空位，允许其他校队成员直接加入
            </Checkbox>
            <label>
              {kind === "summer" ? "多校备注" : "队伍备注"}
              <Input.TextArea
                name="note"
                rows={2}
                maxLength={240}
                defaultValue={team?.note}
                placeholder={
                  kind === "summer" ? "如电赛赛后 VP" : "训练安排、招募要求等"
                }
              />
            </label>
          </>
        )}
        {dialog.type === "round" && (
          <>
            <span>
              {seasonLabel(season)} · {categories[kind]}
            </span>
            <label>
              场次名称
              <Input
                name="label"
                maxLength={60}
                required
                defaultValue={r?.label}
                placeholder="填写比赛站点或场次"
              />
            </label>
            <div className="tp-fields">
              <label>
                {practice ? "训练周（任选一天）" : "开赛日期"}
                <input
                  type="date"
                  name="starts"
                  readOnly={!!r?.contest_id}
                  defaultValue={r?.starts || ""}
                />
              </label>
              {!practice && (
                <label>
                  结束日期
                  <input
                    type="date"
                    name="ends"
                    readOnly={!!r?.contest_id}
                    defaultValue={r?.ends || ""}
                  />
                </label>
              )}
            </div>
            {kind === "invite" && !practice && (
              <Checkbox checked={invite} onChange={(e) => setInvite(e.target.checked)}>
                邀请赛（仅市赛请取消勾选）
              </Checkbox>
            )}
            {kind === "invite" && !practice && invite && (
              <label>本站可用名额
                <Input name="seats" type="number" min={0} step={1} max={2147483647}
                  defaultValue={r?.seats ?? undefined} placeholder="待定请留空" />
              </label>
            )}
            {stage && (
              <Checkbox
                checked={practice}
                onChange={(e) => setPractice(e.target.checked)}
              >
                VP 训练
              </Checkbox>
            )}
            {winter && (
              <label>
                {r?.contest_id
                  ? "关联个人报名赛事（日期由牛客同步）"
                  : "关联个人报名赛事"}
                <Select
                  disabled={!!r?.contest_id}
                  value={eventId}
                  onChange={setEvent}
                  placeholder="选择牛客寒假赛事"
                  options={b.events.map((e) => ({
                    value: e.event_id,
                    label: e.name,
                  }))}
                />
              </label>
            )}
          </>
        )}
        {dialog.type === "entry" && (
          <>
            <span>
              {dateText(dialog.round)}{" "}
              {dialog.team &&
                [
                  dialog.team.captain_name,
                  dialog.team.first_name,
                  dialog.team.second_name,
                ]
                  .filter(Boolean)
                  .join(" / ")}
            </span>
            {m?.automatic && (
              <small className="tp-muted">
                {isVp ? "来自赛事报名" : "来自牛客总榜"}
                ，手动保存后以此处记录为准。
              </small>
            )}
            {readonly ? (
              <p>{m && statusText(m, isVp)} {m?.trained_at?.replace("T", " ")} {m?.verified && "· 已核验"}</p>
            ) : (
              <>
                {isVp && (
                  <div className="tp-vp-field">
                    <span>训练情况</span>
                    <Radio.Group
                      aria-label="训练情况"
                      optionType="button"
                      buttonStyle="solid"
                      value={state}
                      onChange={(e) => setState(e.target.value)}
                      options={["attended", "skip", "official"].map(
                        (value) => ({
                          value,
                          label: stateLabel(value, true),
                        }),
                      )}
                    />
                  </div>
                )}
                {isVp && canRank && (
                  <label>完赛时间（北京时间）
                    <input type="datetime-local" name="trainedAt" required defaultValue={m?.trained_at || ""} />
                  </label>
                )}
                {isVp && canRank && (
                  <label>
                    赛题来源（年份、赛事与站点）
                    <Input
                      name="practice" required
                      maxLength={100}
                      defaultValue={m?.practice_name}
                    />
                  </label>
                )}
                {!isVp && (
                  <label>
                    {winter ? "出勤情况" : "参赛状态"}
                    <Select
                      aria-label={winter ? "出勤情况" : "参赛状态"}
                      value={state}
                      onChange={setState}
                      options={(winter
                        ? ["attended", "absent"]
                        : stage
                          ? regionalStates
                          : teamStates
                      ).map((s) => ({ value: s, label: states[s] }))}
                    />
                  </label>
                )}
                {b.manager && kind === "regional" && !isVp && ["quota","signed","star","attended"].includes(state) && (
                  <>
                    <div className="tp-fields">
                      <label>名额来源<Input name="quotaSource" maxLength={90} defaultValue={m?.quota_source || ""} placeholder="如赛事外卡" /></label>
                      <label>分配权归属<Input name="quotaOwner" maxLength={90} defaultValue={m?.quota_owner || ""} placeholder="队伍或负责人" /></label>
                    </div>
                    <label>适用条件<Input name="quotaConditions" maxLength={240} defaultValue={m?.quota_conditions || ""} /></label>
                  </>
                )}
                {stage && !isVp && state === "star" && (
                  <Checkbox checked={played || !!rank} disabled={!!rank} onChange={e=>setPlayed(e.target.checked)}>
                    已实际打星出赛
                  </Checkbox>
                )}
                {b.manager && stage && !isVp && actual && dialog.round.invitational && (
                  <Checkbox checked={offset} onChange={e=>setOffset(e.target.checked)}>
                    已批准本场完整出赛折抵同阵容下一站新增的 1 场 VP（不加分）
                  </Checkbox>
                )}
                {b.manager && isVp && canRank && (
                  <Checkbox checked={verified} onChange={e=>setVerified(e.target.checked)}>
                    核验通过（已核对三人阵容、完整新题、原赛时长及完赛凭证）
                  </Checkbox>
                )}
                {canRank && (
                  <div className="tp-fields">
                    <label>
                      队伍排名
                      <InputNumber
                        aria-label="队伍排名"
                        min={1}
                        max={2147483647}
                        precision={0}
                        value={rank}
                        onChange={setRank}
                        placeholder="选填"
                      />
                    </label>
                    <label>
                      {isVp ? "等效奖牌" : "奖牌"}
                      <Select
                        aria-label={isVp ? "等效奖牌" : "奖牌"}
                        value={award}
                        onChange={setAward}
                        options={[
                          { value: "", label: "未填写" },
                          ...Object.entries(medals).map(([value, label]) => ({
                            value,
                            label,
                          })),
                        ]}
                      />
                    </label>
                  </div>
                )}
                <label>
                  备注
                  <Input.TextArea
                    name="note"
                    maxLength={240}
                    rows={2}
                    defaultValue={m?.note}
                    placeholder={
                      winter
                        ? "出勤说明（选填）"
                        : isVp
                          ? state === "skip"
                            ? "未参加原因（选填）"
                            : state === "official"
                              ? "正式比赛或参赛人数（选填）"
                              : "训练说明（选填）"
                          : "临时换人、外卡或打星情况（选填）"
                    }
                  />
                </label>
                <label>
                  上传截图（JPG 或 PNG，最大 4 MB）
                  <input
                    type="file"
                    accept="image/jpeg,image/png"
                    onChange={(e) => {
                      const f = e.target.files?.[0];
                      if (f && f.size > 4194304) {
                        e.target.value = "";
                        setFile(undefined);
                        setWarning("请选用不超过 4 MB 的截图");
                        return;
                      }
                      setWarning("");
                      setFile(f);
                      setRemove(false);
                    }}
                  />
                </label>
              </>
            )}
            {m?.image_id && (
              <div>
                <a href={imageUrl(m.image_id)} target="_blank" rel="noreferrer">
                  查看已上传截图 ↗
                </a>
                {!readonly && !file && (
                  <Checkbox
                    style={{ marginLeft: 16 }}
                    checked={remove}
                    onChange={(e) => setRemove(e.target.checked)}
                  >
                    移除截图
                  </Checkbox>
                )}
              </div>
            )}
          </>
        )}
        {warning && <Alert type="warning" title={warning} />}
        <div className="tp-controls">
          {canRemove && (
            <Popconfirm
              title={
                target
                  ? "确定删除这" + (team ? "支队伍" : "个场次") + "？"
                  : "确定清空登记和截图？"
              }
              onConfirm={() =>
                target
                  ? save(
                      (team ? "/teams/" : "/rounds/") +
                        target.id +
                        "?version=" +
                        target.version,
                      undefined,
                      "DELETE",
                    )
                  : submit()
              }
            >
              <Button danger disabled={saving}>
                {target ? "删除" : "清空登记"}
              </Button>
            </Popconfirm>
          )}
          <Button style={{ marginLeft: "auto" }} onClick={close}>
            {readonly ? "关闭" : "取消"}
          </Button>
          {!readonly && (
            <Button type="primary" htmlType="submit" loading={saving}>
              保存
            </Button>
          )}
        </div>
      </form>
    </Modal>
  );
}
