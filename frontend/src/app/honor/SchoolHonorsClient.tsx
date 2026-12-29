"use client";
import { useEffect, useMemo, useState } from "react";
import {
  Alert,
  Button,
  Card,
  Empty,
  Input,
  Select,
  Skeleton,
  Space,
  Statistic,
  Table,
  Tag,
  Typography,
} from "antd";
import {
  DownloadOutlined,
  SearchOutlined,
  TrophyOutlined,
} from "@ant-design/icons";
import axios from "axios";
import Link from "next/link";
import SiteHeader from "../components/SiteHeader";
import HonorPhotos, { type HonorPhotoData } from "../components/HonorPhotos";
import { officialStandings, resultsUrl } from "@/lib/competitions";
import "./honors.css";
import { eventFamilies, isOfficialAward, isStarAward, honorTotals, honorEventCount, filterHonors, honorYear,
  honorTierNames as tierNames, honorResultName as resultName, individualHonor, type IndividualAward } from "@/lib/awardCounts";
type Source = { name: string; url: string };
type Honor = HonorPhotoData & {
  uid: string;
  title: string;
  event?: string;
  academicYear?: string;
  date?: string;
  family?: string;
  tier?: string;
  team?: string;
  members?: string[];
  award?: string;
  contestAward?: string;
  equivalentContestAward?: string;
  individual?: boolean;
  score?: number;
  official?: boolean | null;
  rank?: number;
  officialRank?: number;
  totalTeams?: number;
  totalOfficialTeams?: number;
  teamCountSource?: string;
  location?: string;
  equivalentAward?: string;
  equivalentRank?: number;
  equivalentAwardChecked?: boolean;
  equivalentAwardBasis?: string;
  solved?: number;
  penalty?: number;
  notes?: string;
  sources?: Source[];
};
const awardColor = (name: string) => /金牌|一等奖|特等奖/.test(name) ? 'gold' : /银牌|二等奖/.test(name) ? 'blue' : /铜牌|三等奖/.test(name) ? 'orange' : 'default';

function readTeam(row: Honor): Honor {
  if (!row?.uid || !(row.event || row.title) || (row.members != null && !Array.isArray(row.members))
    || [row.family, row.date, row.contestAward, row.award, row.equivalentContestAward, row.equivalentAward]
      .some(value => value != null && typeof value !== 'string')) {
    throw new Error("成绩记录不完整");
  }
  return {
    ...row,
    academicYear: honorYear(row),
    sources: row.sources?.filter(source => /^https?:\/\//i.test(source?.url)),
  };
}

function Result({ row }: { row: Honor }) {
  const label = resultName(row);
  return <Space wrap size={4}>
    <Tag color={awardColor(label)}>{label}</Tag>
    {row.score != null && <span>{row.score} 分</span>}
    {label === '打星参赛' && <span className="honor-muted">{row.equivalentAwardChecked ? '未达到奖牌线' : '等效奖项待核实'}</span>}
  </Space>;
}

const officialRank = (row: Honor) => row.official === false
  ? <span title="打星队不占正式名次">*</span>
  : `${row.officialRank ?? '—'} / ${row.totalOfficialTeams ?? '—'}`;
const totalRank = (row: Honor) => `${row.rank ?? '—'} / ${row.totalTeams ?? '—'}`;
const dateText = (row: Honor) => row.date || honorYear(row) || '—';
function Entrant({ row }: { row: Honor }) {
  if (row.individual) return row.members?.join("、") || "—";
  return <div>{row.team || "—"}<div className="honor-muted">{row.members?.join("、") || "榜单未提供队员名单"}</div></div>;
}

export default function SchoolHonorsClient() {
  const [records, setRecords] = useState<Honor[]>([]);
  const [loading, setLoading] = useState(true);
  const [missing, setMissing] = useState<string[]>([]);
  const [retry, setRetry] = useState(0);
  const [year, setYear] = useState("all");
  const [family, setFamily] = useState("all");
  const [mode, setMode] = useState("all");
  const [keyword, setKeyword] = useState("");
  useEffect(() => {
    const controller = new AbortController();
    const config = { signal: controller.signal, timeout: 15000 };
    const teams = axios.get("/api/intro/honors", config).then(({data}) => {
      const rows = JSON.parse(data.data?.content?.trim() || "[]");
      if (data.code !== 200 || !Array.isArray(rows)) throw new Error();
      return rows.map(readTeam);
    });
    const people = axios.get<{code: number; data: IndividualAward[]}>("/api/leaderboard/archive/individual-awards", config)
      .then(({data}) => {
        if (data.code !== 200 || !Array.isArray(data.data)) throw new Error();
        return data.data.map(individualHonor);
      });
    Promise.allSettled([teams, people]).then(([team, person]) => {
      if (controller.signal.aborted) return;
      setRecords([...(team.status === 'fulfilled' ? team.value : []), ...(person.status === 'fulfilled' ? person.value : [])]);
      setMissing([...(team.status === 'rejected' ? ['XCPC'] : []), ...(person.status === 'rejected' ? ['蓝桥杯和天梯赛'] : [])]);
      setLoading(false);
    });
    return () => controller.abort();
  }, [retry]);
  const years = useMemo(
    () =>
      [...new Set(records.map(honorYear).filter(Boolean))]
        .sort()
        .reverse(),
    [records],
  );
  const families = useMemo(() => eventFamilies(records), [records]);
  const filtered = useMemo(
    () => filterHonors(records, year, family, mode, keyword),
    [records, year, family, mode, keyword],
  );
  const totals = useMemo(() => honorTotals(filtered), [filtered]);
  const eventCount = useMemo(() => honorEventCount(filtered), [filtered]);
  const officialCount = useMemo(() => filtered.filter(isOfficialAward).length, [filtered]);
  const starCount = useMemo(() => filtered.filter(isStarAward).length, [filtered]);
  const reset = () => { setYear("all"); setFamily("all"); setMode("all"); setKeyword(""); };
  const download = () => {
    const fields = [
      "年份",
      "日期",
      "赛事",
      "类别",
      "赛事阶段",
      "队伍",
      "参赛者",
      "赛事结果",
      "比赛得分",
      "统计口径",
      "正式参赛",
      "总排名",
      "正式排名",
      "总队伍数",
      "正式队伍数",
      "打星等效正式名次",
      "等效奖项计算依据",
      "过题数",
      "来源",
    ];
    const rows = filtered.map((r) => [
      r.academicYear,
      r.date,
      r.event || r.title,
      r.family,
      tierNames[r.tier || ''] || r.tier,
      r.team,
      r.members?.join("、"),
      resultName(r),
      r.score,
      isOfficialAward(r) ? "正式获奖" : isStarAward(r) ? "打星等效获奖" : "参赛记录",
      r.official === true
        ? "正式"
        : r.official === false
          ? "打星 / 非正式"
          : "未注明",
      r.rank,
      r.official === false ? "*" : r.officialRank,
      r.totalTeams,
      r.totalOfficialTeams,
      r.equivalentRank,
      r.equivalentAwardBasis,
      r.solved,
      r.sources?.map((s) => s.url).join(" | "),
    ]);
    const cell = (x: unknown) => {
      let s = String(x ?? "");
      if (/^[=+@-]/.test(s)) s = "'" + s;
      return '"' + s.replaceAll('"', '""') + '"';
    };
    const blob = new Blob(
      [
        "\uFEFF" +
          [fields, ...rows].map((r) => r.map(cell).join(",")).join("\r\n"),
      ],
      { type: "text/csv;charset=utf-8" },
    );
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "BESTI-ACM-成绩档案.csv";
    a.click();
    URL.revokeObjectURL(url);
  };
  const unavailable = missing.length === 2;
  const hasFilters = year !== 'all' || family !== 'all' || mode !== 'all' || !!keyword.trim();
  return (
    <>
      <SiteHeader />
      <main className="content-page-shell school-honors">
        <section className="content-hero content-hero-centered">
          <Tag className="bits-pill" icon={<TrophyOutlined />}>BESTI ACM · HONORS</Tag>
          <Typography.Title className="content-hero-title">校队荣誉与参赛档案</Typography.Title>
        </section>
        <div className="honor-content" aria-busy={loading}>
          {missing.length > 0 && (
            <Alert type={unavailable ? 'error' : 'warning'} showIcon
              title={unavailable ? '比赛成绩加载失败' : missing.join('、') + '成绩加载失败，仅统计已加载的记录'}
              action={<Button size="small" loading={loading} onClick={() => {
                setLoading(true); setRetry(value => value + 1);
              }}>重试</Button>} />
          )}
          <div className="honor-filters">
            <Select aria-label="记录范围" value={mode} onChange={setMode} options={[
              { value: "all", label: "全部参赛记录" },
              { value: "awards", label: "正式获奖" },
              { value: "equivalent", label: "打星等效获奖" },
            ]} />
            <Select aria-label="年份" value={year} onChange={setYear} options={[
              { value: "all", label: "全部年份" },
              ...years.map(value => ({ value, label: value + " 年" })),
            ]} />
            <Select aria-label="赛事系列" value={family} onChange={setFamily} options={[
              { value: "all", label: "全部赛事" },
              ...families.map(value => ({ value, label: value })),
            ]} />
            <Input prefix={<SearchOutlined />} aria-label="搜索比赛、队伍、参赛者或奖项"
              placeholder="搜索战绩" allowClear
              value={keyword} onChange={e => setKeyword(e.target.value)} />
            <div className="honor-actions">
              <Button onClick={reset} disabled={!hasFilters}>重置</Button>
              <Button aria-label="导出当前结果" icon={<DownloadOutlined />} onClick={download} disabled={loading || !filtered.length}>
                <span>导出<span className="honor-long-label">当前结果</span></span>
              </Button>
              <Button type="primary" aria-label="认领历史战绩" href="/history-awards">
                <span>认领<span className="honor-long-label">历史</span>战绩</span>
              </Button>
            </div>
          </div>
          {loading && <Card><Skeleton active paragraph={{ rows: 6 }} /></Card>}
          {!loading && !unavailable && <>
            <div className="honor-stats">
              {[
                { label: '正式获奖', value: officialCount },
                { label: '打星等效获奖', value: missing.includes('XCPC') ? '—' : starCount },
                { label: '收录比赛', value: eventCount },
                { label: '参赛记录', value: filtered.length },
              ].map(item => <Card key={item.label}><Statistic title={item.label} value={item.value} /></Card>)}
            </div>
            <Card>
              <div className="honor-summary">
                {['XCPC（队次）','个人赛（人次）'].map((label, i) => {
                  const group = totals.filter(t => (t.family === 'XCPC') === (i === 0));
                  const failed = missing.includes(i === 0 ? 'XCPC' : '蓝桥杯和天梯赛');
                  const columns = group[0].counts.filter((c, index) =>
                    !['特等奖', '优秀奖'].includes(c.name) || group.some(t => t.counts[index].official > 0));
                  return <table key={label} className="honor-totals" aria-label={label}>
                    <thead><tr><th scope="col">{label}</th>{columns.map(c => <th key={c.name} scope="col">{c.name}</th>)}</tr></thead>
                    <tbody>{group.map(t => <tr key={t.name}>
                      <th scope="row">{t.name}</th>
                      {t.counts.filter(c => columns.some(col => col.name === c.name)).map(c =>
                        <td key={c.name}><strong>{failed ? '—' : c.official}</strong>{c.starred > 0 && <span>（+{c.starred}）</span>}</td>)}
                    </tr>)}</tbody>
                  </table>;
                })}
              </div>
              {starCount > 0 && <p className="honor-note">括号内为打星等效获奖数。</p>}
            </Card>
            <Card>
              <Table<Honor>
                rowKey="uid"
                dataSource={filtered}
                key={JSON.stringify([year, family, mode, keyword.trim()])}
                pagination={{
                  responsive: true,
                  defaultPageSize: 20,
                  showSizeChanger: true,
                  showTotal: n => `共 ${n} 条记录`,
                }}
                locale={{ emptyText: <Empty description={hasFilters ? "当前筛选下暂无记录" : "暂无参赛记录"} /> }}
                expandable={{
                  rowExpandable: r => !r.individual,
                  expandedRowRender: r => (
                    <div className="honor-details">
                      {r.notes && <p>{r.notes}</p>}
                      {(r.solved != null || r.penalty != null) && <p>{[
                        r.solved != null && `通过 ${r.solved} 题`,
                        r.penalty != null && `罚时 ${r.penalty}`,
                      ].filter(Boolean).join(" · ")}</p>}
                      {r.teamCountSource && <p>队伍数来源为 {r.teamCountSource}</p>}
                      {r.official === false && r.equivalentRank != null && <p>打星等效名次为第 {r.equivalentRank} 名</p>}
                      {r.equivalentAwardBasis && <p>{r.equivalentAwardBasis}</p>}
                      <Space wrap>
                        <Link href={`/history-awards?uid=${encodeURIComponent(r.uid)}`}>认领这条战绩</Link>
                        {r.sources?.map(s => <a key={s.name + s.url} href={s.url} target="_blank" rel="noopener noreferrer">
                          {s.name || '成绩来源'} ↗
                        </a>)}
                      </Space>
                      <HonorPhotos item={r} mode="detail" />
                    </div>
                  ),
                }}
                columns={[
                  {
                    title: "比赛",
                    render: (_, r) => {
                      const source = officialStandings(r.sources);
                      return <div className="honor-event">
                        <strong>{r.individual ? r.title : <a href={source || resultsUrl('history-' + r.uid)} target="_blank" rel="noopener noreferrer">{r.event || r.title}</a>}</strong>
                        <div className="honor-meta">
                          {r.family && <Tag>{r.family}</Tag>}
                          {r.tier && <Tag>{tierNames[r.tier] || r.tier}</Tag>}
                          {!r.individual && !source && <span className="honor-muted">仅本校成绩</span>}
                          <HonorPhotos item={r} mode="links" />
                        </div>
                        <div className="honor-mobile">
                          <Entrant row={r} />
                          <div className="honor-meta"><Result row={r} /><span className="honor-muted">{dateText(r)}</span></div>
                          {!r.individual && <div className="honor-meta honor-muted">
                            <span>正式排名 {officialRank(r)}</span><span>全部排名 {totalRank(r)}</span>
                          </div>}
                        </div>
                      </div>;
                    },
                  },
                  { title: "队伍 / 参赛者", responsive: ["md"], width: 188, render: (_, r) => <Entrant row={r} /> },
                  { title: "赛事结果", responsive: ["md"], width: 178, render: (_, r) => <Result row={r} /> },
                  { title: "时间", responsive: ["md"], width: 120, render: (_, r) => dateText(r) },
                  { title: "正式排名 / 正式队伍数", responsive: ["md"], width: 170, render: (_, r) => r.individual ? "—" : officialRank(r) },
                  { title: "全部排名 / 总队伍数", responsive: ["md"], width: 160, render: (_, r) => r.individual ? "—" : totalRank(r) },
                ]}
              />
            </Card>
          </>}
          <p className="honor-footer">
            <Space wrap size={[16, 6]}>
              <Link href="/team-space">我的参赛档案</Link>
              <a href="https://board.xcpcio.com/" target="_blank" rel="noopener noreferrer">XCPCIO ↗</a>
              <a href="https://cpcfinder.com/school/611fb81c-32da-4445-970b-a12d69e47039" target="_blank" rel="noopener noreferrer">CPCFinder ↗</a>
              <a href={"https://heimaom.cn/#/school/" + encodeURIComponent("北京电子科技学院")} target="_blank" rel="noopener noreferrer">XCPCRating ↗</a>
            </Space>
          </p>
        </div>
      </main>
    </>
  );
}
